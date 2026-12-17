# Phreox HQ Bot — Ignis (`phreox-hq-bot`)

**Ignis** is the official flagship bot for **Phreox HQ — Official Space**, built on Java 25 and the `phreox-bot-sdk`.

## Features

- **Welcome & Self-Assignable Roles (`WelcomeModule`)**: Branded Ember-orange (`#FF5A1F`) welcome embeds on member join with quick-start buttons (`ignis:roles`, `ignis:rules`, `ignis:tester-info`) and an interactive `/rolepanel` for notification & platform roles (`Updates Ping`, `Dev Updates`, `Tester Interest`, `Linux`, `Windows`, `macOS`, `Android`, `Web`).
- **Moderation & AutoMod (`ModerationModule`)**: Full staff toolkit (`/warn`, `/warnings`, `/clearwarns`, `/timeout`, `/kick`, `/ban`, `/purge`, `/temprole`), automatic 3-strike 1h timeout escalation backed by thread-safe JSON persistence (`WarningStore`), live color-coded `#audit-log` embeds, and `AutoMod` (sliding-window flood detector + external invite blocker with `phreox.talk` & `phreox.com` allowlist).
- **Support & Bug Report Tickets (`SupportTicketModule`)**: Interactive `/ticketpanel` with `ignis:ticket:open` button creating private temporary support channels and `ignis:ticket:close` archiving summaries to `#audit-log`.
- **Community & Telemetry (`CommunityModule`)**: Live `/status`, `/release`, `/news`, scheduled new-release announcer for `#announcements`, live button-voting `/poll` with Unicode progress bars, `/embed`, `/search`, `/serverinfo`, `/userinfo`, `/volt`, and auto-generated `/help`.

## Building

From the repository root:

```bash
mvn -pl phreox-bot-sdk,phreox-hq-bot test package
```

This produces the standalone runnable shaded JAR at:

```text
phreox-hq-bot/target/phreox-hq-bot.jar
```

## Configuration

Set environment variables (or pass `--KEY=VALUE` CLI flags):

| Variable | Required | Default | Description |
| --- | --- | --- | --- |
| `PHREOX_BOT_TOKEN` | Yes | — | Bot bearer token created in Phreox Settings → Bots |
| `PHREOX_SERVICE_URL` | No | `https://service.phreox.talk` | Base URL of the Phreox service |
| `PHREOX_HQ_SPACE_ID` | No | `""` | Space ID of Phreox HQ (used for slash registration & watchers) |
| `PHREOX_HQ_WELCOME_CHANNEL` | No | `""` | Channel ID where new member welcome cards are posted |
| `PHREOX_HQ_LOG_CHANNEL` | No | `""` | Channel ID for color-coded `#audit-log` moderation embeds |
| `PHREOX_HQ_ANNOUNCEMENTS_CHANNEL` | No | `""` | Channel ID where new Phreox releases are announced |
| `PHREOX_HQ_SUPPORT_CHANNEL` | No | `""` | Support desk channel ID |
| `PHREOX_HQ_PREFIX` | No | `!` | Prefix for text commands (slash commands work simultaneously) |
| `PHREOX_HQ_DATA_DIR` | No | `data` | Directory where `ignis-state.json` is stored |
| `PHREOX_HQ_STAFF_ROLES` | No | `""` | Comma-separated staff role IDs or names exempt from AutoMod |

## Running

```bash
export PHREOX_BOT_TOKEN="your-bot-token"
export PHREOX_HQ_SPACE_ID="space-id"
export PHREOX_HQ_WELCOME_CHANNEL="welcome-channel-id"
export PHREOX_HQ_LOG_CHANNEL="audit-log-channel-id"
export PHREOX_HQ_ANNOUNCEMENTS_CHANNEL="announcements-channel-id"
java -jar phreox-hq-bot/target/phreox-hq-bot.jar
```

## Command Reference

All commands work via both native `/` slash commands and the configured prefix (default `!`):

### Welcome & Support
- `/rolepanel` — Post the interactive self-assignable HQ roles panel (`manageRoles`)
- `/ticketpanel` — Post the interactive Support / Bug Report ticket panel (`manageChannels`)

### Moderation
- `/warn <user> <reason>` — Issue a warning; every 3rd warning auto-escalates to a 1h timeout
- `/warnings <user>` — Display a member's warning history
- `/clearwarns <user>` — Clear all warnings for a member
- `/timeout <user> <duration> [reason]` — Timeout a member (`15m`, `2h`, `7d`, etc.)
- `/kick <user> [reason]` — Kick a member from the space
- `/ban <user> [reason]` — Ban a member from the space
- `/purge <count>` — Bulk-delete up to 100 recent channel messages
- `/temprole <user> <role> <duration>` — Assign a temporary timed role

### Community & Utility
- `/status` — Live Phreox service health, latency, and cluster nodes
- `/release [channel]` — Latest release artifact, SHA-256, and download URL
- `/news` — Latest official Phreox news items
- `/poll <question> | <opt1> | <opt2> [| ...]` — Live interactive button poll with Unicode progress bars
- `/embed <title> | <description> [| #hexcolor]` — Post a custom styled embed (`manageMessages`)
- `/search <query>` — Search space messages
- `/serverinfo` — Space statistics, channels, roles, and Volt level
- `/userinfo [user]` — Member roles and warning summary
- `/volt` — Active Volt count and level for the space
- `/help [command]` — Auto-generated categorized command reference
