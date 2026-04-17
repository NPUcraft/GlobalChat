# GlobalChat (Velocity)

A **Velocity 3.x** plugin for network-wide chat: multiple channels, MiniMessage templates, per-channel server allow lists, cooldowns, `@` mentions, history, and admin broadcasts via `/gb`.

**中文:** [README.md](./README.md)

---

## Features

- Players opt in with `/g on [channel]`; messages are formatted and delivered across allowed backends.
- Per-channel `allowed-servers` and `deliver-to-opted-out` (whether players with global chat off still receive that channel).
- Admin `/gb` can target the sender’s current channel or a chosen channel, optionally **current backend only**.
- Optional history, `@` mention notifications, cooldowns, auto-on-join, and more.

---

## Requirements


| Item  | Version                              |
| ----- | ------------------------------------ |
| Java  | **17** (`maven.compiler.release=17`) |
| Maven | **3.6.3+** (enforced at build time)  |
| Proxy | **Velocity 3.x** (API `3.4.0`)       |


Runtime: the packaged jar **only shades SnakeYAML** (relocated). **MiniMessage / Adventure** come from **Velocity**; deploy on a matching Velocity build.

---

## Installation

1. Put `globalchat-*.jar` in the Velocity `plugins/` folder.
2. Start the proxy. The plugin creates `config.yml` under its data directory (`@DataDirectory`). Optional `lang/<locale>.yml` overrides; missing files fall back to bundled language packs.
3. Edit `config.yml`, then `/g reload` (permission required) or restart.

> **Two console lines per chat:** often one is the proxy’s own log and one is GlobalChat’s `[GlobalChat] ...`. Set `chat.log-player-messages-to-console` to `false` to disable the plugin’s extra line.

---

## Configuration (`config.yml`)

On first run the plugin copies the default `config.yml` from the jar. Below is the structure and behavior; keys match the generated file.

### Language

- `language`: e.g. `en_US`, `zh_CN` — maps to `lang/en_us.yml`, `lang/zh_cn.yml` (common variants are normalized).

### Channels (`channels`)

```yml
channels:
  default:
    format: "<reset>{reply_to}<gray>[{channel}]</gray> <dark_gray>[{server}]</dark_gray> <green>{player}</green><gray>:</gray> <white>{message}</white>"
    allowed-servers: []
    # deliver-to-opted-out: false
```


| Key                    | Purpose                                                                                                                |
| ---------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| `format`               | MiniMessage template; must include `{message}`                                                                         |
| `allowed-servers`      | Backend registration allow list; `[]` or omitted = no restriction                                                      |
| `deliver-to-opted-out` | Also deliver to players who turned global chat off (`/g off`); **players on a different channel still do not receive** |


**Blocked backend:** If a player is on a channel but their current server is **not** in that channel’s `allowed-servers`, they get `chat.server-not-allowed` and the message is **not** forwarded to normal backend chat.

Channel ids are normalized to **lowercase**.

### Chat (`chat`)

Common keys: `max-message-length`, `message-prefix`, `cooldown-seconds`, `auto-on-join`, history settings, `mention-highlights`, `mention-ping-sound`, `log-player-messages-to-console`, `server-display-names` (registration name → `{server}` display).

`@` mentions follow Java Edition username rules (up to 16 chars after `@`, letters/digits/underscore); only players **on this proxy** are highlighted.

**MiniPlaceholders (optional)**

- `chat.mini-placeholders` (default `false`): when `true`, channel `format`, `admin-broadcast` templates, and `message-prefix` may include [MiniPlaceholders](https://github.com/MiniPlaceholders/MiniPlaceholders) MiniMessage tags in addition to built-in `{player}` / `{message}` / … .
- Install the `miniplaceholders` plugin on the proxy (same plugin id). GlobalChat declares it as an **optional** dependency; without it the proxy still runs, but expansion tags won’t resolve.
- Parse **context is the sender**: global chat + history use the original sender (if offline, global tags only, no audience context); `/gb` uses the executing `CommandSource`. One formatted line is shared with all recipients (not per-viewer parsing).

### Admin broadcast (`admin-broadcast`)

```yml
admin-broadcast:
  format: "..."
  wrap-width: 48
  fullscreen:
    title: "..."
    subtitle: "..."
    fade-in: 10
    stay: 70
    fade-out: 20
```

`wrap-width` controls automatic line wrapping for broadcast text (Unicode code points, `0` = disabled, default `48`).  
For `title` / `both`, an optional non-negative integer **after the mode** sets title stay in **seconds**; `chat` mode does not consume a leading number. See [Commands → `/gb](#admin-broadcast-gb)`.

**Broadcast auto-wrap (`wrap-width`) — behavior and limitations**

- The plugin splits the body using `wrap-width`, then sends **one** chat (or subtitle) component that contains Adventure line breaks between segments.
- **This is not guaranteed** to render as multiple visible lines everywhere: some **client versions**, **resource packs / fonts**, **GUI scale**, or other **chat/HUD plugins** (including on backends) may flatten multi-line components, truncate, or reflow so it still **looks** like a single line.
- If wrapping appears broken, try: disable other chat-related plugins for a quick A/B test; use a smaller `wrap-width` (e.g. `32`) and a message clearly longer than that width; or send **several** short `/gb` lines instead of one long one.
- With `wrap-width` set to `0`, **no** automatic wrapping is applied; only newlines you type in the command would be preserved (usually impractical, so treat `0` as “no auto-wrap”).

### Message overrides (`messages`, optional)

Non-empty values override the active `lang/<locale>.yml`:

- `no-permission`, `toggle-on`, `toggle-off`, `usage`, `chat-cooldown`, `server-not-allowed`

---

## Permissions


| Node                                      | Purpose                                                                                            |
| ----------------------------------------- | -------------------------------------------------------------------------------------------------- |
| `globalchat.send.<channelId>`             | Send in that channel                                                                               |
| `globalchat.command`                      | `/g` admin subcommands (`list`, `on`, `off`, `history`, …); `info` does not need this |
| `globalchat.reload`                       | `/g reload`                                                                                        |
| `globalchat.broadcast`                    | `/gb`, `/globalchatbroadcast` (**console is not checked**)                                         |
| `globalchat.bypass.cooldown`              | Bypass send cooldown                                                                               |
| `globalchat.`* / `globalchat.admin` / `*` | Depends on your permissions plugin                                                                 |


---

## Commands

### `/g` (alias: `/globalchat`)

```text
/g <list|history|info|on|off|reload> [channel|page]

/g info
/g reload
/g list
/g on [channel]
/g off
/g history [page]
```


| Subcommand           | Effect                                                     |
| -------------------- | ---------------------------------------------------------- |
| `/g on [channel]`    | Enable channel; omitted id = **first** channel in config   |
| `/g off`             | Disable global channel chat                                |
Tab completion respects permissions and prefix.

### Admin broadcast: `/gb`

**Alias:** `/globalchatbroadcast`  
**Permission:** `globalchat.broadcast` for players; console is trusted.

```text
/gb [chat|title|both] [staySeconds] [--channel <id>|--channel=<id>] [-c <id>] [--current-server|--local] <message>
```


| Mode    | Display      |
| ------- | ------------ |
| `chat`  | Chat only    |
| `title` | Title only   |
| `both`  | Chat + title |


**Default targeting**

- **Player:** recipients follow the sender’s **active channel** (same channel + `deliver-to-opted-out` rules + `allowed-servers`).
- **Console:** defaults to channel `default` (or first channel if missing).

**Flags**

- `--channel <id>` / `--channel=<id>` / `-c <id>`: target channel.
- `--current-server` / `--local` (or `local` / `current-server`): only players on the sender’s **current** backend (console: typically no extra server filter).

**Examples**

```text
/gb maintenance notice
/gb --channel games event notice
/gb both 8 --channel games --current-server restart soon
```

---

## Template placeholders

Rendered with **Adventure MiniMessage**.

### Channel template (`channels.<id>.format`)

With `chat.mini-placeholders` enabled and MiniPlaceholders installed, templates may also contain expansion tags from registered expansions, alongside the built-in keys below.


| Placeholder  | Meaning                                               |
| ------------ | ----------------------------------------------------- |
| `{reply_to}` | Reply prefix placeholder (kept for compatibility; usually empty) |
| `{player}`   | Sender name                                           |
| `{message}`  | Body                                                  |
| `{server}`   | Backend name (via `chat.server-display-names` if set) |
| `{proxy}`    | Fixed `proxy`                                         |
| `{channel}`  | Channel id                                            |
| `{ping}`     | Ping (ms)                                             |
| `{uuid}`     | UUID                                                  |


### Admin templates (`admin-broadcast` / `fullscreen`)


| Placeholder         | Meaning                                                                   |
| ------------------- | ------------------------------------------------------------------------- |
| `{player}`          | Sender (player name or `Console`)                                         |
| `{message}`         | Broadcast text                                                            |
| `{server}`          | Sender-related server (with display-name mapping)                         |
| `{proxy}`           | Proxy label                                                               |
| `{channel}`         | **Target channel id for this broadcast** (not a fixed `broadcast` string) |
| `{ping}` / `{uuid}` | `—` for broadcasts                                                        |


---

## Signed chat (1.19.1+) and SignedVelocity

Since **1.19.1**, chat may be signed; unsafe cancellation at the proxy can disconnect players.


| Setup                        | Behavior                                                                                                                              |
| ---------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- |
| **No SignedVelocity**        | To avoid kicks, forwarding is not forcibly blocked for 1.19.1+ clients; backends may still see local chat → possible duplicate lines. |
| **SignedVelocity installed** | Forwarding can be blocked safely; channel chat usually shows only the global line.                                                    |


Detection: plugin id `signedvelocity` (and name/main class containing `signedvelocity`). Upstream expects the component on **both proxy and every backend**. See the [SignedVelocity README](https://github.com/4drian3d/SignedVelocity/blob/main/README.md). GlobalChat logs detection on startup; use `/velocity plugins` to verify.

---

## Building from source

```bash
mvn package
```

