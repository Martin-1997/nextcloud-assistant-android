# Server compatibility

The app supports every Nextcloud major that is still in maintenance, with the
Assistant release that major ships. Nextcloud maintains three majors at a time,
for about a year each ([Maintenance and Release
Schedule](https://github.com/nextcloud/server/wiki/Maintenance-and-Release-Schedule)).

**Support window: Nextcloud 33 to 35** (as of December 2026).

| Server | Maintenance | Stable Assistant |
| --- | --- | --- |
| 35 (Hub 26 Summer) | until September 2027 | 4.2 |
| 34 (Hub 26 Spring) | until June 2027 | 3.5 |
| 33 (Hub 26 Winter) | until February 2027 | 3.5 |
| 32 and older | ended | not supported: the app shows a warning banner |

## How the app decides

After login the app reads `ocs/v2.php/cloud/capabilities`:

- `version.major`: the Nextcloud major
- `capabilities.assistant.version`: the installed Assistant version
- `capabilities.assistant.enabled`: whether the Assistant is on for this user

Each feature below has a minimum Assistant version (the first release whose
web UI offers it) and, where the server API is the limit, a minimum Nextcloud
major. A feature the pair doesn't have is hidden and its endpoint is never
called. If the versions are unknown, the feature stays off. An admin may run an
older Assistant than the one shipped for the server; the Assistant version
decides then. The rules live in `domain/Compatibility.kt` (`Feature`).

## Feature matrix

Always available on every supported pair: chat (sessions, send, regenerate,
rename, delete, titles on request, agent action confirmation, example requests
when the Context Agent is installed), every task type with forms built from the
server's shapes, task history, file inputs and outputs (preview, download,
save, share link), "notify me when ready" (also withdraw it), task type
categories and provider names when the server sends them.

| Feature (`Feature`) | Needs | NC 33 + Assistant 3.5 | NC 34 + Assistant 3.5 | NC 35 + Assistant 4.2 |
| --- | --- | :---: | :---: | :---: |
| Chat memories (`ChatMemories`) | Assistant 3.1 | on | on | on |
| Markdown chat answers (`ChatMarkdown`) | Assistant 3.2 | on | on | on |
| Streamed partial answers (`ChatStreaming`) | Assistant 4.0 | off | off | on |
| Reasoning on demand (`ChatReasoning`) | Assistant 4.0 | off | off | on |
| Stop generating (`ChatCancelGeneration`) | Assistant 4.1 | off | off | on |
| Delete several conversations (`ChatBulkDelete`) | Assistant 4.1 | off | off | on |
| Automatic chat titles (`ChatAutoTitles`) | Assistant 4.2 | off | off | on |
| Queue position (`TaskQueuePosition`) | Assistant 4.1, Nextcloud 35 | off | off | on |

## Not in the app yet

Assistant 4.x web features that the app does not offer yet, on any server:
assignments (scheduled tasks), the per-user system prompt, skills and the memory
folder, user-defined MCP servers, multimodal and voice chat, message search,
starting a new conversation from a message, and push notifications for chat
replies.

## Moving the window

When a major reaches end of life:

1. Update `SupportWindow.MAINTAINED_MAJORS` in `domain/Compatibility.kt`.
2. Update the tables above and the README.
3. Vendor the test app for the new major: `docker/vendor-testing-app.sh <major>`,
   and update the CI matrix in `.github/workflows/ci.yml`.

`CompatibilityTest` fails if this matrix and `Feature` disagree.
