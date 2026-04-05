import { describe, expect, it, vi } from "vitest";
import {
  createBlobTransferClient,
  type BlobTransferDescriptor,
  type MultipartCreateDescriptorResponse,
  type MultipartCompletedPart,
  type MultipartDescriptorIssuer,
} from "./blobTransferClient";

type HttpClientRequest = NonNullable<Parameters<typeof createBlobTransferClient>[0]>["request"];

function descriptor(overrides: Partial<BlobTransferDescriptor> = {}): BlobTransferDescriptor {
  return {
    kind: "DOWNLOAD",
    method: "GET",
    url: "https://example.invalid/blob",
    headers: {},
    expirationEnforced: true,
    browserExecutable: true,
    authRequirement: "NONE",
    responseHeadersToCapture: [],
    ...overrides,
  };
}

describe("blobTransferClient", () => {
  it("routes desktop-session descriptors through same-origin browser paths", async () => {
    vi.stubGlobal("window", {
      location: {
        href: "http://localhost:5173/",
        protocol: "http:",
      },
    });

    const request = vi.fn(async (config: unknown) => ({
      status: 200,
      data: "",
      headers: {},
      config,
      statusText: "OK",
    }));
    const client = createBlobTransferClient({
      request: request as unknown as HttpClientRequest,
    });

    await client.execute(
      descriptor({
        authRequirement: "DESKTOP_SESSION",
        browserExecutable: false,
        method: "PUT",
        url: "http://localhost:8085/blobs/tenants/demo/projects/demo/imports/incoming/proof.pptx",
      }),
      { body: "payload" }
    );

    expect((request.mock.calls[0]?.[0] as { url?: string } | undefined)?.url).toBe(
      "/blobs/tenants/demo/projects/demo/imports/incoming/proof.pptx"
    );

    vi.unstubAllGlobals();
  });

  it("executes descriptor payloads and captures configured headers", async () => {
    const request = vi.fn(async (config: unknown) => ({
      status: 200,
      data: "ok",
      headers: {
        etag: '"etag-123"',
      },
      config,
      statusText: "OK",
    }));
    const client = createBlobTransferClient({
      request: request as unknown as HttpClientRequest,
    });

    const result = await client.execute(
      descriptor({
        kind: "MULTIPART_COMPLETE",
        method: "POST",
        payloadBase64: "cGF5bG9hZA==",
        responseHeadersToCapture: ["ETag"],
      }),
      { responseType: "text" }
    );

    expect(request).toHaveBeenCalledTimes(1);
    expect((request.mock.calls[0]?.[0] as { data?: unknown } | undefined)?.data).toBeInstanceOf(
      Uint8Array
    );
    expect(result.capturedHeaders).toEqual({ ETag: '"etag-123"' });
    expect(result.bodyText).toBe("ok");
  });

  it("maps strict desktop 401s to a normalized desktop auth error", async () => {
    const client = createBlobTransferClient({
      request: vi.fn(async () => {
        throw {
          response: {
            status: 401,
          },
        };
      }),
    });

    await expect(
      client.execute(
        descriptor({
          authRequirement: "DESKTOP_SESSION",
          browserExecutable: false,
        })
      )
    ).rejects.toMatchObject({
      code: "DESKTOP_AUTH_REQUIRED",
      status: 401,
    });
  });

  it("retries transient failures before succeeding", async () => {
    const request = vi
      .fn()
      .mockRejectedValueOnce({ response: { status: 503 } })
      .mockResolvedValueOnce({
        status: 200,
        data: "recovered",
        headers: {},
        statusText: "OK",
        config: {},
      });
    const client = createBlobTransferClient({
      request: request as unknown as HttpClientRequest,
    });

    const result = await client.execute(descriptor(), { retries: 1, retryDelayMs: 0 });

    expect(request).toHaveBeenCalledTimes(2);
    expect(result.status).toBe(200);
  });

  it("orchestrates multipart upload through create, bind, parts, and complete", async () => {
    const request = vi
      .fn()
      .mockResolvedValueOnce({
        status: 200,
        data: "<InitiateMultipartUploadResult><UploadId>upload-123</UploadId></InitiateMultipartUploadResult>",
        headers: {},
        statusText: "OK",
        config: {},
      })
      .mockResolvedValueOnce({
        status: 200,
        data: "",
        headers: { etag: '"etag-1"' },
        statusText: "OK",
        config: {},
      })
      .mockResolvedValueOnce({
        status: 200,
        data: "",
        headers: { etag: '"etag-2"' },
        statusText: "OK",
        config: {},
      })
      .mockResolvedValueOnce({
        status: 200,
        data: "",
        headers: {},
        statusText: "OK",
        config: {},
      });
    const client = createBlobTransferClient({
      request: request as unknown as HttpClientRequest,
    });

    const issuer: MultipartDescriptorIssuer = {
      bindUpload: vi.fn(async () => undefined),
      issuePart: vi.fn(async (_sessionToken, partNumber) => ({
        descriptor: descriptor({
          kind: "MULTIPART_UPLOAD_PART",
          method: "PUT",
          url: `https://example.invalid/part/${partNumber}`,
          responseHeadersToCapture: ["ETag"],
        }),
        capabilities: { multipartUploadSupported: true },
      })),
      issueComplete: vi.fn(async (_sessionToken, parts) => ({
        descriptor: descriptor({
          kind: "MULTIPART_COMPLETE",
          method: "POST",
          url: "https://example.invalid/complete",
          payloadBase64: btoa(
            JSON.stringify(
              parts.map((part: MultipartCompletedPart) => ({
                partNumber: part.partNumber,
                etag: part.etag,
              }))
            )
          ),
        }),
        capabilities: { multipartUploadSupported: true },
      })),
      issueAbort: vi.fn(async () => ({
        descriptor: descriptor({
          kind: "MULTIPART_ABORT",
          method: "DELETE",
          url: "https://example.invalid/abort",
        }),
        capabilities: { multipartUploadSupported: true },
      })),
    };

    const createResponse: MultipartCreateDescriptorResponse = {
      descriptor: descriptor({
        kind: "MULTIPART_CREATE",
        method: "POST",
        url: "https://example.invalid/create",
      }),
      capabilities: { multipartUploadSupported: true },
      sessionToken: "session-123",
    };

    const result = await client.executeMultipartUpload(
      createResponse,
      [
        { partNumber: 1, body: "part-1" },
        { partNumber: 2, body: "part-2" },
      ],
      issuer
    );

    expect(issuer.bindUpload).toHaveBeenCalledWith("session-123", "upload-123");
    expect(issuer.issuePart).toHaveBeenCalledTimes(2);
    expect(issuer.issueComplete).toHaveBeenCalledWith("session-123", [
      { partNumber: 1, etag: '"etag-1"' },
      { partNumber: 2, etag: '"etag-2"' },
    ]);
    expect(result).toEqual({
      uploadId: "upload-123",
      completedParts: [
        { partNumber: 1, etag: '"etag-1"' },
        { partNumber: 2, etag: '"etag-2"' },
      ],
    });
  });
});
