# dlq-triage-agent-java

A small Java console agent that triages a **simulated** dead-letter queue with Claude. The tool loop is written by hand, with no agent framework, so every request, tool call, and result is visible.

This is the Java version of [dlq-triage-agent-dotnet](https://github.com/ByteSizeBrews/dlq-triage-agent-dotnet). Both use the same messages, tools, prompt, model, effort, and ten-call limit.

> **Synthetic data only.** The seven messages are hard-coded in `DlqStore.java`. There is no real queue, broker, or customer data here. Don't point it at real messages.

## What it does

1. Sends one prompt listing the message ids.
2. Claude calls `get_dlq_message(id)` to read each message.
3. Claude calls `classify(id, category)` with `transient`, `poison`, `code-bug`, or `unknown`.
4. When Claude stops asking for tools, the program prints the recorded labels and lists any message left unlabelled. Claude's written summary is in the trace.

It only reads and labels. It cannot requeue, delete, or fix anything, and labels are kept in memory.

## Requirements

- JDK 27. To build with another version (17 or later), change `languageVersion` in `build.gradle.kts`
- An Anthropic API key with API credit
- The official [`anthropic-java`](https://github.com/anthropics/anthropic-sdk-java) SDK, which Gradle downloads automatically

## Run it

Set the key in PowerShell. `Read-Host` keeps it out of your command history:

```powershell
$env:DLQ_AGENT_API_KEY = Read-Host "Paste API key"
```

Then, from the repository folder:

```powershell
.\gradlew.bat run
```

On macOS or Linux, use `./gradlew run`.

If you save the key as a Windows user environment variable instead, open a new terminal before running. Don't put the key in source code or in any file you might commit.

| Environment variable | Required | Meaning |
|---|---|---|
| `DLQ_AGENT_API_KEY` | Yes | Your API key |
| `AGENT_MODEL` | No | Model id. Default `claude-opus-5-5` |

**Cost:** this version hasn't been run against the API yet. One run of the .NET version used 6,052 input and 1,768 output tokens, about $0.06 at $4 / $20 per million tokens. Check current pricing. Your token counts will vary.

## Test it

```powershell
.\gradlew.bat test
```

The tests use a fake model, so they need no key and cost nothing.

## Trace

Each run writes the request and response bodies to the console and to `logs/trace-<UTC time>.jsonl` in the project folder. Headers and the API key are not logged. The bodies include message contents, which is acceptable only because the data is synthetic.

## How the loop stops

| Stop reason | Behavior |
|---|---|
| `tool_use` | Run every tool call, send all results in one user message, call again |
| `end_turn` | Done |
| `refusal` | Fail with the refusal category. No fallback model, on purpose (see below) |
| `max_tokens` | Fail. The reply was cut off |
| Anything else | Fail |
| 10 calls without `end_turn` | Fail |

A content block the loop doesn't recognize also fails the run. No tool runs for a reply that fails any of these checks.

**Why no fallback model:** the agent reads message bodies it didn't write. Retrying a refused request on another model could let whoever wrote a message influence which model handles it, so the run stops instead.

## Files

Source files are in `src/main/java/com/bytesizebrews/dlqtriage/`.

| File | Purpose |
|---|---|
| `AgentLoop.java` | The loop |
| `DlqTools.java` | Tool definitions, validation, and dispatch |
| `DlqStore.java` | The synthetic messages |
| `TraceLog.java` | Console and `.jsonl` logging |
| `Main.java` | Wiring |
| `src/test/java/` | Tool tests, and loop tests against a fake model |

## Troubleshooting

**`PKIX path building failed`** means Java doesn't trust the certificate it received. Antivirus software or a proxy that inspects HTTPS traffic can cause this. On Windows, you can make Java use the Windows certificate store for the current terminal:

```powershell
$env:JAVA_TOOL_OPTIONS = "-Djavax.net.ssl.trustStoreType=Windows-ROOT"
```

Java then trusts every certificate authority Windows trusts, including the one doing the inspection. Software that inspects the traffic can read what you send, including your API key. If a Gradle daemon is already running, stop it with `.\gradlew.bat --stop` and try again.

## Known limits

- All messages share one conversation, so text in one message could influence how others are labelled.
- Input validation checks that an id exists and a category is allowed. It cannot tell whether the label is correct, or whether the model was manipulated into choosing it.
- Claude can end its turn without labelling every message. The program lists those ids but doesn't retry them.
- A second `classify` call for the same message overwrites the first label.
- This is a learning project, not production code.
