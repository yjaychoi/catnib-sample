import type { AxiosRequestConfig, AxiosResponse } from "axios";
import axios from "axios";

export type BlobTransferKind =
  | "DOWNLOAD"
  | "UPLOAD"
  | "MULTIPART_CREATE"
  | "MULTIPART_UPLOAD_PART"
  | "MULTIPART_COMPLETE"
  | "MULTIPART_ABORT";

export type BlobTransferAuthRequirement = "NONE" | "DESKTOP_SESSION";

export interface BlobTransferDescriptor {
  kind: BlobTransferKind;
  method: "GET" | "HEAD" | "PUT" | "POST" | "DELETE";
  url: string;
  headers: Record<string, string>;
  expiresAt?: string | null;
  expirationEnforced: boolean;
  browserExecutable: boolean;
  authRequirement: BlobTransferAuthRequirement;
  payloadBase64?: string | null;
  responseHeadersToCapture?: string[];
}

export type RawBlobTransferDescriptor = {
  authRequirement?: string;
  browserExecutable?: boolean;
  expirationEnforced?: boolean;
  expiresAt?: string | null;
  headers?: Record<string, string>;
  kind?: string;
  method?: string;
  payloadBase64?: string | null;
  responseHeadersToCapture?: string[];
  url?: string;
};

export interface BlobTransferCapabilities {
  multipartUploadSupported: boolean;
}

export interface BlobTransferDescriptorResponse {
  descriptor: BlobTransferDescriptor;
  capabilities: BlobTransferCapabilities;
}

export interface MultipartCreateDescriptorResponse extends BlobTransferDescriptorResponse {
  sessionToken: string;
}

export interface MultipartCompletedPart {
  partNumber: number;
  etag: string;
}

export interface MultipartPartInput {
  partNumber: number;
  body: Blob | Uint8Array | ArrayBuffer | string;
}

export interface MultipartDescriptorIssuer {
  bindUpload(sessionToken: string, uploadId: string): Promise<void>;
  issuePart(sessionToken: string, partNumber: number): Promise<BlobTransferDescriptorResponse>;
  issueComplete(
    sessionToken: string,
    parts: MultipartCompletedPart[]
  ): Promise<BlobTransferDescriptorResponse>;
  issueAbort(sessionToken: string): Promise<BlobTransferDescriptorResponse>;
}

export interface BlobTransferExecutionOptions {
  body?: Blob | Uint8Array | ArrayBuffer | string;
  signal?: AbortSignal;
  retries?: number;
  retryDelayMs?: number;
  responseType?: "text" | "arraybuffer" | "none";
  onUploadProgress?: (loaded: number, total?: number) => void;
  onDownloadProgress?: (loaded: number, total?: number) => void;
}

export interface MultipartExecutionOptions {
  signal?: AbortSignal;
  retries?: number;
  retryDelayMs?: number;
  onPartUploadProgress?: (partNumber: number, loaded: number, total?: number) => void;
}

export interface BlobTransferExecutionResult {
  status: number;
  headers: Record<string, string>;
  capturedHeaders: Record<string, string>;
  bodyText?: string;
  bodyBytes?: Uint8Array;
}

export type BlobTransferErrorCode =
  | "DESCRIPTOR_ERROR"
  | "HTTP_ERROR"
  | "NETWORK_ERROR"
  | "DESKTOP_AUTH_REQUIRED";

export class BlobTransferExecutionError extends Error {
  readonly code: BlobTransferErrorCode;
  readonly status?: number;

  constructor(
    code: BlobTransferErrorCode,
    message: string,
    options?: { status?: number; cause?: unknown }
  ) {
    super(message);
    this.name = "BlobTransferExecutionError";
    this.code = code;
    this.status = options?.status;
    if (options?.cause !== undefined) {
      (this as Error & { cause?: unknown }).cause = options.cause;
    }
  }
}

type HttpClient = {
  request<T = unknown>(config: AxiosRequestConfig): Promise<AxiosResponse<T>>;
};

export function normalizeBlobTransferDescriptor(
  descriptor: RawBlobTransferDescriptor
): BlobTransferDescriptor {
  if (!descriptor.kind || !descriptor.method || !descriptor.url || !descriptor.authRequirement) {
    throw new Error("Blob transfer descriptor response was missing required fields");
  }

  return {
    authRequirement: descriptor.authRequirement as BlobTransferDescriptor["authRequirement"],
    browserExecutable: descriptor.browserExecutable ?? false,
    expirationEnforced: descriptor.expirationEnforced ?? false,
    expiresAt: descriptor.expiresAt ?? null,
    headers: descriptor.headers ?? {},
    kind: descriptor.kind as BlobTransferDescriptor["kind"],
    method: descriptor.method as BlobTransferDescriptor["method"],
    payloadBase64: descriptor.payloadBase64 ?? null,
    responseHeadersToCapture: descriptor.responseHeadersToCapture ?? [],
    url: descriptor.url,
  };
}

function normalizeResponseHeaders(headers: unknown): Record<string, string> {
  if (!headers || typeof headers !== "object") {
    return {};
  }

  return Object.entries(headers as Record<string, unknown>).reduce<Record<string, string>>(
    (accumulator, [key, value]) => {
      if (typeof value === "string") {
        accumulator[key] = value;
      } else if (Array.isArray(value)) {
        accumulator[key] = value.join(", ");
      } else if (value != null) {
        accumulator[key] = String(value);
      }
      return accumulator;
    },
    {}
  );
}

function decodeBase64Payload(payloadBase64: string): Uint8Array {
  if (typeof atob !== "function") {
    throw new BlobTransferExecutionError(
      "DESCRIPTOR_ERROR",
      "Base64 decoding is not available in this runtime"
    );
  }

  const binary = atob(payloadBase64);
  return Uint8Array.from(binary, (char) => char.charCodeAt(0));
}

function parseUploadId(xml: string | undefined): string {
  if (!xml) {
    throw new BlobTransferExecutionError(
      "DESCRIPTOR_ERROR",
      "Multipart create response did not include a body"
    );
  }

  const match = xml.match(/<UploadId>([^<]+)<\/UploadId>/);
  if (!match) {
    throw new BlobTransferExecutionError(
      "DESCRIPTOR_ERROR",
      "Multipart create response did not contain an UploadId"
    );
  }
  return match[1];
}

function defaultResponseType(descriptor: BlobTransferDescriptor): "text" | "arraybuffer" | "none" {
  switch (descriptor.kind) {
    case "DOWNLOAD":
      return "arraybuffer";
    case "MULTIPART_CREATE":
    case "MULTIPART_COMPLETE":
      return "text";
    default:
      return "none";
  }
}

function shouldRetry(status?: number): boolean {
  return status === undefined || status >= 500;
}

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function isAxiosLikeError(error: unknown): error is {
  response?: AxiosResponse;
  message?: string;
} {
  return typeof error === "object" && error !== null;
}

function resolveRequestBody(
  descriptor: BlobTransferDescriptor,
  providedBody: BlobTransferExecutionOptions["body"]
): Blob | Uint8Array | ArrayBuffer | string | undefined {
  if (descriptor.payloadBase64) {
    if (providedBody !== undefined) {
      throw new BlobTransferExecutionError(
        "DESCRIPTOR_ERROR",
        "Descriptor already includes a signed payload and should not be given an additional body"
      );
    }
    return decodeBase64Payload(descriptor.payloadBase64);
  }

  if (
    (descriptor.kind === "UPLOAD" || descriptor.kind === "MULTIPART_UPLOAD_PART") &&
    providedBody === undefined
  ) {
    throw new BlobTransferExecutionError(
      "DESCRIPTOR_ERROR",
      `Descriptor kind ${descriptor.kind} requires a request body`
    );
  }

  return providedBody;
}

function resolveRequestUrl(descriptor: BlobTransferDescriptor): string {
  if (descriptor.authRequirement !== "DESKTOP_SESSION" || typeof window === "undefined") {
    return descriptor.url;
  }

  if (window.location.protocol === "file:") {
    return descriptor.url;
  }

  try {
    const descriptorUrl = new URL(descriptor.url, window.location.href);
    return `${descriptorUrl.pathname}${descriptorUrl.search}${descriptorUrl.hash}`;
  } catch {
    return descriptor.url;
  }
}

export function createBlobTransferClient(httpClient: HttpClient = axios) {
  async function execute(
    descriptor: BlobTransferDescriptor,
    options: BlobTransferExecutionOptions = {}
  ): Promise<BlobTransferExecutionResult> {
    const retries = options.retries ?? 0;
    const retryDelayMs = options.retryDelayMs ?? 100;
    const responseType = options.responseType ?? defaultResponseType(descriptor);
    const requestBody = resolveRequestBody(descriptor, options.body);

    let attempt = 0;
    while (true) {
      try {
        const response = await httpClient.request<unknown>({
          method: descriptor.method,
          url: resolveRequestUrl(descriptor),
          headers: descriptor.headers,
          data: requestBody,
          signal: options.signal,
          responseType: responseType === "arraybuffer" ? "arraybuffer" : "text",
          onUploadProgress:
            options.onUploadProgress == null
              ? undefined
              : (event) => options.onUploadProgress?.(event.loaded, event.total ?? undefined),
          onDownloadProgress:
            options.onDownloadProgress == null
              ? undefined
              : (event) => options.onDownloadProgress?.(event.loaded, event.total ?? undefined),
        });

        const normalizedHeaders = normalizeResponseHeaders(response.headers);
        const capturedHeaders = (descriptor.responseHeadersToCapture ?? []).reduce<
          Record<string, string>
        >((accumulator, headerName) => {
          const matchedEntry = Object.entries(normalizedHeaders).find(
            ([responseHeader]) => responseHeader.toLowerCase() === headerName.toLowerCase()
          );
          if (matchedEntry) {
            accumulator[headerName] = matchedEntry[1];
          }
          return accumulator;
        }, {});

        return {
          status: response.status,
          headers: normalizedHeaders,
          capturedHeaders,
          bodyText:
            responseType === "text" && typeof response.data === "string"
              ? response.data
              : undefined,
          bodyBytes:
            responseType === "arraybuffer" && response.data instanceof ArrayBuffer
              ? new Uint8Array(response.data)
              : undefined,
        };
      } catch (error) {
        const status = isAxiosLikeError(error) ? error.response?.status : undefined;
        if (status === 401 && descriptor.authRequirement === "DESKTOP_SESSION") {
          throw new BlobTransferExecutionError(
            "DESKTOP_AUTH_REQUIRED",
            "Desktop transfer requires the negotiated desktop session transport",
            { status, cause: error }
          );
        }

        if (attempt < retries && shouldRetry(status)) {
          attempt += 1;
          await delay(retryDelayMs);
          continue;
        }

        if (status !== undefined) {
          throw new BlobTransferExecutionError(
            "HTTP_ERROR",
            `Blob transfer failed with HTTP ${status}`,
            { status, cause: error }
          );
        }

        throw new BlobTransferExecutionError(
          "NETWORK_ERROR",
          isAxiosLikeError(error) && error.message ? error.message : "Blob transfer request failed",
          { cause: error }
        );
      }
    }
  }

  async function executeMultipartUpload(
    createResponse: MultipartCreateDescriptorResponse,
    parts: MultipartPartInput[],
    issuer: MultipartDescriptorIssuer,
    options: MultipartExecutionOptions = {}
  ): Promise<{ uploadId: string; completedParts: MultipartCompletedPart[] }> {
    const createResult = await execute(createResponse.descriptor, {
      signal: options.signal,
      retries: options.retries,
      retryDelayMs: options.retryDelayMs,
      responseType: "text",
    });

    const uploadId = parseUploadId(createResult.bodyText);
    await issuer.bindUpload(createResponse.sessionToken, uploadId);

    const completedParts: MultipartCompletedPart[] = [];
    try {
      for (const part of parts) {
        const partDescriptor = await issuer.issuePart(createResponse.sessionToken, part.partNumber);
        const partResult = await execute(partDescriptor.descriptor, {
          body: part.body,
          signal: options.signal,
          retries: options.retries,
          retryDelayMs: options.retryDelayMs,
          onUploadProgress:
            options.onPartUploadProgress == null
              ? undefined
              : (loaded, total) => options.onPartUploadProgress?.(part.partNumber, loaded, total),
        });
        const etag = partResult.capturedHeaders["ETag"] ?? partResult.capturedHeaders["etag"];
        if (!etag) {
          throw new BlobTransferExecutionError(
            "DESCRIPTOR_ERROR",
            `Multipart part ${part.partNumber} did not return an ETag`
          );
        }
        completedParts.push({ partNumber: part.partNumber, etag });
      }

      const completeDescriptor = await issuer.issueComplete(
        createResponse.sessionToken,
        completedParts
      );
      await execute(completeDescriptor.descriptor, {
        signal: options.signal,
        retries: options.retries,
        retryDelayMs: options.retryDelayMs,
        responseType: "text",
      });
    } catch (error) {
      try {
        const abortDescriptor = await issuer.issueAbort(createResponse.sessionToken);
        await execute(abortDescriptor.descriptor, {
          signal: options.signal,
          retries: options.retries,
          retryDelayMs: options.retryDelayMs,
          responseType: "none",
        });
      } catch {
        // Best-effort abort. Preserve the original failure as the control-plane result.
      }
      throw error;
    }

    return { uploadId, completedParts };
  }

  return {
    execute,
    executeMultipartUpload,
  };
}
