# Discord Integration

Discord support is an optional notification provider inside the diagnostics service. It
does not require a Discord bot and does not affect local diagnostics when disabled.

## Setup

1. Create one or more Discord webhooks.
2. Export the URLs as environment variables, for example:

```powershell
$env:LAZZ_DISCORD_CRITICAL_WEBHOOK = "https://discord.com/api/webhooks/..."
$env:LAZZ_DISCORD_ERRORS_WEBHOOK   = "https://discord.com/api/webhooks/..."
```

3. Configure destinations in `plugins/LazzEngine/diagnostics.yml`:

```yaml
diagnostics:
  discord:
    enabled: true
    username: "LazzEngine Diagnostics"
    destinations:
      critical:
        enabled: true
        webhook-env: "LAZZ_DISCORD_CRITICAL_WEBHOOK"
        severities: [CRITICAL]
      errors:
        enabled: true
        webhook-env: "LAZZ_DISCORD_ERRORS_WEBHOOK"
        severities: [ERROR]
```

4. `/lazz diagnostics reload`.
5. `/lazz diagnostics discord test errors`.

The full webhook is never logged, displayed in menus or exported. Prefer `webhook-env`.
`webhook-url` exists for local testing only.

## Routing

A destination can filter by:

- severity list;
- included/excluded modules;
- included/excluded services;
- minimum interval;
- maximum messages per minute.

An incident may match multiple destinations; each destination has its own rate window.
Configuration is designed to avoid duplicate delivery to the same destination.

## Notifications

- First eligible occurrence: new incident embed.
- Severity increase: escalation embed.
- Manual resolution: resolved embed.
- Health recovery: recovery embed.
- Periodic summary for incidents that keep recurring.
- Manual test notification.

Embeds include server identity, environment, network/region, module/version, service,
operation, exception, source location, incident id, status, occurrences, timestamps and
a truncated sanitized message. Long values are truncated to real Discord limits.

## Delivery guarantees

- HTTP runs on a dedicated dispatcher thread, never the game thread.
- Bounded queue (256). Critical messages can evict non-critical messages when full.
- Timeouts, limited retries (3), exponential backoff and HTTP 429 `retry_after` support.
- HTTP 401/403/404 are permanent failures and are not retried.
- HTTP 5xx and network failures are retried within the limit.
- Per-destination circuit breaker opens after 5 consecutive failures for 60 seconds.
- Queue overflow, rate limiting and failures increment local metrics; they do **not**
  create diagnostic incidents recursively.
- Shutdown cancels safely; diagnostics persistence still flushes locally.

## Updating the original message

`diagnostics.discord.message-updates` is enabled by default. Webhook creation requests
`?wait=true`, captures the returned message id and stores the association:

```
incident -> destination -> Discord message id
```

When the incident accumulates occurrences, the engine PATCHes the original embed at most
once per `interval-seconds` (default 60s), updating occurrences, last-seen time, severity,
status and recovery state. If Discord returns 404/401/403 or the message was deleted, the
reference is removed and future occurrences fall back to periodic summaries. Updates are
rate-limited and never sent per individual occurrence.

## Multiple servers

All servers may share the same Discord channel. Each embed includes the stable server id,
display name, network, environment, region and instance id. Incident ids contain the
server id plus a random component, so local incidents from different servers are never
merged. Short ids are local administrative labels.

## Mentions and formatting

`allowed_mentions` is empty by default (`parse`, `users`, `roles` all empty). The
sanitizer neutralizes `@everyone` and `@here`, strips control characters and masks
webhook/token/password/Authorization/IP/email/path patterns. This is best-effort, not a
secret scanner. Authorized mentions are not exposed in RC.4.

## Commands

```
/lazz diagnostics discord status
/lazz diagnostics discord test [destination]
```

Required permission: `lazzengine.diagnostics.discord`.

## Alert example (text representation)

The following is a text representation of an embed produced by the local HTTP mock,
not a screenshot:

```text
CRITICAL — LZ-000001
Server: DayZ Survival #01
Environment: PRODUCTION
Network: VoxyGames
Region: EU-West
Instance: survival-eu-01
Module: VoxyHolograms 0.2.0
Service: HologramRenderer
Operation: updateHologram
Exception: java.lang.IllegalStateException
Source: DisplayHologram.kt:247
Status: OPEN
Occurrences: 12
First seen: 2026-12-10T20:00:00Z
Last seen: 2026-12-10T20:05:00Z

Message: Failed to update hologram metadata
```

`Source`/`Exception`/module/service are omitted or shown as `n/a` when unavailable. Long
text is truncated to Discord limits and sanitized.

## Setup for administrators

1. Open Discord → Server Settings → Integrations → Webhooks.
2. Create a webhook, choose the destination channel and copy the URL.
3. Store it in the server host environment variable named by the destination
   (`webhook-env`), for example `LAZZ_DISCORD_ERRORS_WEBHOOK`. Never put it in a public
   repository or screenshot.
4. Edit `plugins/LazzEngine/diagnostics.yml`:
   - set `diagnostics.discord.enabled: true`;
   - keep the destination's `webhook-env` matching the environment variable;
   - enable only the severities you want routed there.
5. Restart the server (so the process sees the environment variable), then run
   `/lazz diagnostics reload` and `/lazz diagnostics discord test errors`.
6. Use `lazz diagnostics discord status` to verify destination state.

If you cannot edit server environment variables, `webhook-url` exists only for local
testing; do not store it in version control.

## Failure behavior

If Discord is down or misconfigured:

- the server continues normally;
- local incidents and persistence continue;
- failed notifications are counted and shown in `discord status`;
- the circuit breaker prevents a retry storm;
- no incident is generated for the Discord failure itself (avoids recursion).
