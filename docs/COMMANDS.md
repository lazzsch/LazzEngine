# Commands and Permissions

LazzEngine registers `/lazz` (alias `/lazzengine`), `/lm` and `/vrestart`. Module
commands are registered through the module command DSL and unregistered on disable/unload.

> The `/lazz` and `/lm` command nodes carry the base permission `lazzengine.modules` in
> `plugin.yml`. Staff using diagnostics in-game should also have that base permission in
> addition to the specific `lazzengine.diagnostics.*` node they need.

## Module commands

```text
/lazz modules <subcommand>
/lm <subcommand>
```

With no arguments, a player opens the module/admin main menu (`/lm` also supports legacy
`list/info/enable/disable/reload/load` directly). Console must provide a subcommand.

| Command | Description | Permission |
|---|---|---|
| `/lazz modules list` | List installed modules and enabled state | `lazzengine.modules` |
| `/lazz modules info <id>` | Show module name/id/version/status | `lazzengine.modules` + `module.info` |
| `/lazz modules enable <id>` | Enable a loaded module | `lazzengine.modules` + `module.enable` |
| `/lazz modules disable <id>` | Disable a module/dependents | `lazzengine.modules` + `module.disable` |
| `/lazz modules load <id>` | Scan/load a module without enabling | `lazzengine.modules` + `module.load` |
| `/lazz modules unload <id>` | Disable and unload a module | `lazzengine.modules` + `module.unload` |
| `/lazz modules reload <id> [SAFE\|ISOLATED]` | Validate and reload a module graph | `lazzengine.modules` + `module.reload` |
| `/lazz modules update <id>` | Apply `<id>.jar.pending` with validation/backup/rollback | `lazzengine.modules` + `module.update` |
| `/lazz modules rollback <id>` | Restore the latest backup through a safe transaction | `lazzengine.modules` + `module.rollback` |
| `/lazz modules reload-plan <id> [SAFE\|ISOLATED]` | Show the planned affected graph | `lazzengine.modules` + `module.reload` |
| `/lazz modules dependencies <id>` | Show dependency graph details | `lazzengine.modules` + `module.info` |
| `/lazz modules diagnose <id>` | State, generation, services, resources, loader, backups, reload history | `lazzengine.modules` + `module.info` |
| `/lazz modules health` | Engine module health overview | `lazzengine.modules` + `module.info` |

`module.all` is a parent permission with children for `lazzengine.modules` and all
`module.*` action permissions. `module.services` controls access to the service log
settings menu from the module menu.

## Diagnostics commands

`/lazz diagnostics ...` is handled before the module menu. Console is supported for all
non-menu operations; `/lazz diagnostics menu` requires a player.

| Command | Description | Permission |
|---|---|---|
| `/lazz diagnostics` or `... status` | Server identity, incident counts, health summary, Discord counters | `lazzengine.diagnostics.view` |
| `/lazz diagnostics list [severity] [status]` | List up to 20 incidents sorted by severity | `lazzengine.diagnostics.view` |
| `/lazz diagnostics view <id>` | Show incident header/message/location/times; stack and causes require details | `lazzengine.diagnostics.view`; stack/causes `lazzengine.diagnostics.details` |
| `/lazz diagnostics acknowledge <id> [note]` | Mark acknowledged | `lazzengine.diagnostics.manage` |
| `/lazz diagnostics investigate <id> [note]` | Mark investigating | `lazzengine.diagnostics.manage` |
| `/lazz diagnostics resolve <id> [note]` | Mark resolved (administrative only) | `lazzengine.diagnostics.resolve` |
| `/lazz diagnostics suppress <id> [minutes] [note]` | Suppress notifications for N minutes (or indefinitely without minutes) | `lazzengine.diagnostics.suppress` |
| `/lazz diagnostics reopen <id> [note]` | Reopen an incident | `lazzengine.diagnostics.manage` |
| `/lazz diagnostics export <id>` | Write sanitized report to `diagnostics/exports/` | `lazzengine.diagnostics.export` |
| `/lazz diagnostics discord status` | Destination states and counters | `lazzengine.diagnostics.discord` |
| `/lazz diagnostics discord test [destination]` | Queue a test notification | `lazzengine.diagnostics.discord` |
| `/lazz diagnostics reload` | Reload `diagnostics.yml` | `lazzengine.diagnostics.config` |
| `/lazz diagnostics menu` | Open diagnostics admin centre | `lazzengine.diagnostics.view` |

`list` accepts a severity name (`DEBUG`, `INFO`, `WARNING`, `ERROR`, `CRITICAL`) and a
status name (`OPEN`, `ACKNOWLEDGED`, `INVESTIGATING`, `RESOLVED`, `SUPPRESSED`) as
positional arguments. Invalid values are ignored as filters.

## Restart commands

| Command | Description | Permission |
|---|---|---|
| `/vrestart` or `/vrestart menu` | Open restart admin menu (player) | `lazzengine.restart` |
| `/vrestart start` or `/vrestart now` | Force immediately scheduled restart flow | `lazzengine.restart` |
| `/vrestart reload` | Reload `restart.yml` | `lazzengine.restart` |

## Module commands

Modules register their own commands through `registerCommands`/`CommandRegistry`. The
command DSL supports permissions, subcommand permissions, hidden roots/subcommands,
cooldowns, permission/cooldown messages, typed arguments (`STRING`, `INTEGER`, `PLAYER`,
`DOUBLE`, `BOOLEAN`) and chat/action-bar message mode. Module commands are unregistered
on disable/unload and reloaded with the module generation.

## Permission hierarchy

```text
module.all
|- lazzengine.modules
|- module.load
|- module.unload
|- module.services
|- module.enable
|- module.disable
|- module.reload
|- module.update
|- module.rollback
`- module.info

lazzengine.diagnostics.all
|- lazzengine.diagnostics.view
|- lazzengine.diagnostics.logs
|- lazzengine.diagnostics.details
|- lazzengine.diagnostics.manage
|- lazzengine.diagnostics.resolve
|- lazzengine.diagnostics.suppress
|- lazzengine.diagnostics.export
|- lazzengine.diagnostics.discord
|- lazzengine.diagnostics.config
`- lazzengine.diagnostics.notify
   `- lazzengine.diagnostics.view

lazzengine.restart
```

All default to `op` in the bundled `plugin.yml`. Operators can use every command unless a
permission manager overrides them. Do not grant diagnostics details/export/config to
untrusted players; they can expose sanitized internal errors.

See [Configuration](CONFIGURATION.md), [Diagnostics](DIAGNOSTICS.md) and
[Security notes](DIAGNOSTICS.md#security).
