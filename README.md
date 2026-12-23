<p align="center">
  <img src="docs/logo.png" alt="Catnib logo" width="140">
</p>

# Catnib

Catnib is a personal side project: a computer-assisted translation (CAT) tool, built between November 2025 and April 2026.

Translators tend to prefer local apps and familiar experiences, while their employers want SaaS. Catnib serves both from one core, which is why it uses a ports-and-adapters (hexagonal) architecture. The same Java modules run in two forms.

- **Desktop:** an Electron shell around a single Spring Boot process, with SQLite, an in-memory event bus and local file storage.
- **SaaS:** separate services with PostgreSQL row-level security, Kafka, Redis and S3.

Cheap code changes are now often taken as a reason to skip architectures like this. Catnib still needed one, because the same core has to run as a local desktop app and as SaaS. That requirement comes from the product, and it does not go away because code got cheaper to change.

It was built with AI coding agents, in an early spec-driven style where every plan file was committed to the repository.

![The translation editor: Korean source segments on the left and English targets on the right, with matching colors on each pair of bold, link and color tags](docs/images/editor.png)

*The desktop build with a Korean DOCX file open. Inline formatting from the file appears as tags, and the opening and closing tag of each pair share a color.*

## Status

This is a proof of concept, not a usable product.

Working in the desktop build, from the UI:

- Creating projects and importing DOCX, PPTX and XLSX files through the Okapi Framework, with inline tags kept.
- Translating segment by segment: insert source tags, copy the source, save drafts, and confirm.
- Splitting and joining segments, and editing segment metadata.
- Handing a finished translation step off and exporting it back to the source format with its formatting.
- Browsing translation memories.

Backend only, with no UI:

- Creating translation memories, editing their entries, and substring and regex search on both databases.
- Tenant isolation, role-based authorization, rate limiting, and realtime events over WebSocket.

Not implemented:

- Sentence segmentation. Each paragraph is imported as one segment and has to be split by hand. Splits are only possible at spaces and tags, so they do not work for languages written without them, such as Japanese and Chinese.
- Any link between the editor and translation memories. Confirmed translations are not saved to one, and the editor offers no matches.
- Fuzzy TM matching. There are trigram indexes, but no similarity scoring.
- Any LLM or machine translation feature.
- Termbases, QA checks, and realtime collaboration in the document editor. A translation that drops tags from the source can be confirmed without a warning.
- Undo in the translation box, and the preview, comments and problems panels.

Some plans under `docs/archive/` describe things that were never built.

## Layout

Everything that runs is under `proof-of-concept/`.

| Path | Purpose |
|------|---------|
| `backend/contracts` | Protobuf definitions for gRPC and events |
| `backend/app-platform` | Shared security, tenancy, events, cache, storage and rate limiting |
| `backend/editor-service` | Projects, documents, segments and translation steps |
| `backend/document-io-service` | File import and export through Okapi |
| `backend/tm-service` | Translation memories and search |
| `backend/realtime-hub` | WebSocket gateway |
| `backend/desktop-bundle` | The modules above in one process, with the SQLite and local adapters |
| `frontend/web-client` | React client used by both builds |
| `frontend/desktop` | Electron shell |

`AGENTS.md` holds the coding conventions the agents worked from. `mockups/` holds the HTML mockups the UI was built from.

## Running it

You need Java 25 and Node.js 22. The SaaS build and most backend tests also need Docker. The bundled SQLite extension covers macOS and Windows only, so the desktop build does not run on Linux.

The Gradle wrapper jar is not committed. Generate it once with a local Gradle install:

```bash
cd proof-of-concept/backend
gradle wrapper --gradle-version 9.2.1
```

Desktop backend:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:bootRun --args='--spring.profiles.active=desktop --catnib.desktop.auth.mode=PERMISSIVE --catnib.desktop.secret-negotiation.enabled=false'
```

This command turns authentication off and the server listens on all network interfaces, so use it on a trusted network only. The REST API is then on http://localhost:8085, with its OpenAPI document at `/v3/api-docs`. Data goes to `~/.catnib-poc`.

Web client, in a second terminal while the backend is running. The API clients are generated from the running backend and are not committed:

```bash
cd proof-of-concept/frontend/web-client
npm install
VITE_API_URL=http://localhost:8085 npm run generate:api
VITE_API_URL=http://localhost:8085 npm run dev:desktop
```

Then open http://127.0.0.1:5174. The SaaS and Electron steps are in [`proof-of-concept/README.md`](proof-of-concept/README.md#getting-started).

Backend tests. `:desktop-bundle:test` runs without Docker, the other modules need it:

```bash
cd proof-of-concept/backend
./gradlew :desktop-bundle:test
./gradlew test
```

Web client tests:

```bash
cd proof-of-concept/frontend/web-client
npm install
npm test
```

## Known limitations

- In the desktop build, calls between modules still go through in-process gRPC, and generated protobuf types reach the use cases (15 of 62 use case files import them).
- The domain entities are JPA entities and the repository interfaces extend Spring Data, so the domain is not independent of persistence.
- The PostgreSQL and SQLite repositories are largely duplicated. The two document repositories are about 1,600 lines each and mostly the same.
- The SQL for translation steps is in one class of over 3,400 lines, `TranslationStepJdbcRepositorySupport`.
- Multi-tenancy, rate limiting and realtime were built before document import and editing.
- The desktop build does not retry when SQLite reports a locked database, so one of two imports sent at the same moment can fail.
- Only DOCX import and export have automated tests. PPTX and XLSX were checked by hand.
- There was no CI during development.

## What I would do differently now

This was almost a year ago, and it shows bad spec-driven development practices, as I was figuring it out at the time. Every plan file created was committed to the repo.

What I'd do differently now is keep all markdown documentation in the repo as the ground truth: `AGENTS.md` always loaded, other docs updated as relevant to each task, and documentation always updated together with the code. Keeping a log of all plans feeds too much stale info to agents, as I've come to find out.

I also wouldn't force calls between modules through gRPC and protobuf when everything runs in one process, as the desktop build does.

## Provenance

The history was filtered before publication. Vendored upstream sources, early planning documents about them, documents that quoted third-party code, AI chat transcripts, editor configuration and private notes were removed, along with a few lines that referred to them. Commits that became empty were dropped. The author's name was replaced with a GitHub handle throughout. The remaining commits keep their original messages and order. They also keep their original dates, except for the final development work (`OKP7`), which was combined into one commit with a new message and is dated when it was committed to this repository.

## Acknowledgements

[OpenXLIFF Filters](https://github.com/rmraya/OpenXLIFF), [Swordfish](https://github.com/rmraya/Swordfish) and [RemoteTM](https://github.com/rmraya/RemoteTM) by Rodolfo M. Raya (Maxprograms), [amaGama](https://github.com/translate/amagama) and [Cline](https://github.com/cline/cline) were studied during the design phase. No code from them is included. Import and export are built on the [Okapi Framework](https://okapiframework.org/), and one class is derived from it, as noted in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).

## License

Elastic License 2.0, see [`LICENSE`](LICENSE). Third-party components are listed in [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md).
