# Phreox Discord Migrator

Standalone, **strictly read-only** Java 25 (JDA 5) CLI tool that reads a Discord server's structure (metadata, icon, roles, permissions, categories, channels, and role permission overrides) and creates or updates a Phreox Space via the `phreox-service` HTTP API.

## Read-Only Discord Bot Setup

This tool **never modifies anything on Discord** and requires **zero privileged Gateway intents**.

1. Go to the [Discord Developer Portal](https://discord.com/developers/applications) and create an application + bot.
2. Leave all **Privileged Gateway Intents** (`Presence Intent`, `Server Members Intent`, `Message Content Intent`) **disabled**. Only the non-privileged `GUILDS` intent is used.
3. Invite the bot to your Discord server with the minimal read-only permission **`VIEW_CHANNEL` (permission bit `1024`)**:

```bash
java -jar target/phreox-discord-migrator.jar --invite-url <YOUR_APPLICATION_CLIENT_ID>
```

Or open directly:

```text
https://discord.com/oauth2/authorize?client_id=<YOUR_APPLICATION_CLIENT_ID>&scope=bot&permissions=1024
```

## Build

From the repository root:

```bash
mvn -pl phreox-discord-migrator test package
```

This produces the runnable fat JAR at:
`phreox-discord-migrator/target/phreox-discord-migrator.jar`

## Usage

### Dry-Run & Export `SpaceDoc` JSON (no Phreox API calls)

```bash
java -jar phreox-discord-migrator/target/phreox-discord-migrator.jar \
  --discord-token "$DISCORD_TOKEN" \
  --guild-id "$DISCORD_GUILD_ID" \
  --dry-run \
  --output space-preview.json
```

### Create a New Phreox Space (Username / Password Login)

```bash
java -jar phreox-discord-migrator/target/phreox-discord-migrator.jar \
  --discord-token "$DISCORD_TOKEN" \
  --guild-id "$DISCORD_GUILD_ID" \
  --phreox-url "https://api.phreox.talk" \
  --phreox-user "alice" \
  --phreox-password "secret"
```

### Update an Existing Phreox Space (Bearer Token)

```bash
java -jar phreox-discord-migrator/target/phreox-discord-migrator.jar \
  --discord-token "$DISCORD_TOKEN" \
  --guild-id "$DISCORD_GUILD_ID" \
  --phreox-url "https://api.phreox.talk" \
  --phreox-token "$PHREOX_TOKEN" \
  --space-id "<EXISTING_SPACE_UUID>"
```

## CLI Flags & Environment Variables

| Flag | Environment Variable | Description |
|---|---|---|
| `--discord-token <token>` | `DISCORD_TOKEN` | Discord bot token |
| `--guild-id <id>` | `DISCORD_GUILD_ID` | Discord server (guild) ID |
| `--phreox-url <url>` | `PHREOX_SERVICE_URL` | Base URL of `phreox-service` |
| `--phreox-token <token>` | `PHREOX_TOKEN` | Existing Phreox bearer session token |
| `--phreox-user <username>` | `PHREOX_USERNAME` | Phreox username (used with `--phreox-password`) |
| `--phreox-password <pass>` | `PHREOX_PASSWORD` | Phreox password |
| `--phreox-code <2fa>` | `PHREOX_CODE` | Optional 2FA code for `/api/v1/auth/login` |
| `--space-id <uuid>` | `PHREOX_SPACE_ID` | Update an existing space (`PUT /api/v1/spaces/{spaceId}`) |
| `--dry-run` | — | Map Discord guild without calling Phreox |
| `--output, -o <file.json>` | — | Write mapped `SpaceDoc` JSON to a file |
| `--skip-icon` | — | Skip downloading and embedding the Discord server icon |
| `--invite-url <client-id>` | — | Print minimal read-only bot invite URL (`permissions=1024`) |
| `--help, -h` | — | Print CLI usage |
