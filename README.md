# FileShare

Share a file with the player you are playing with by sending a share code in chat.

`/sharefiles share <path>` publishes one file from your own disk over a local port and prints a code like `UBU0E-ZYBP-K867-2NHM`. The other side runs `/sharefiles get <code>` and, once you agree, the file streams straight from your machine to theirs. Nothing is uploaded anywhere in between, and the file never leaves its folder.

| Jar | Minecraft | Fabric API |
| --- | --- | --- |
| `fileshare-1.0.3+26.1.jar` | 26.1, 26.1.1, 26.1.2 | 0.144.0+ |
| `fileshare-1.0.3+26.2.jar` | 26.2 | 0.152.1+ |
| `fileshare-1.0.3+26.3.jar` | 26.3 | 0.160.5+ |
| `fileshare-1.0.3+26.4.jar` | 26.4, 26.4.1 | 0.169.5+ |

Fabric Loader 0.20.1+ and Java 25 are required. The mod id is `sharefiles`, so remove any older `fileshare` jar before installing.

## Commands

| Command | Description |
| --- | --- |
| `/sharefiles share <path> [allow|deny] <player>` | Publish a file and print its share code. Optionally pre-allow or deny one player |
| `/sharefiles tell <player> [file]` | Send an invite over private message. Without a file, the newest share is used |
| `/sharefiles get <code> [dir]` | Download by code. Defaults to `.minecraft/sharefiles` |
| `/sharefiles list` | Queue, newest entry on top |
| `/sharefiles allow <player> <file>` | Let that player download this file |
| `/sharefiles deny <player> <file>` | Block that player from this file |
| `/sharefiles pause <player> in:<file>` | Pause one download, the `.part` is kept |
| `/sharefiles resume <player> in:<file>` | Continue it |
| `/sharefiles cancel <player> in:<file>` | Drop it and delete the `.part` |
| `/sharefiles pause @a` | Pause every download |
| `/sharefiles pause @task 2` | Act on queue entry 2 |
| `/sharefiles status` | Port, advertised address, router mapping, every local address |
| `/sharefiles ip <address>` / `ip auto` | Pin or release the advertised address |

Paths may start with `~/` or be relative to `.minecraft`. A space in a file name is written as `_`. One file can be up to 10 GB. An unknown code answers with a red bold `Invalid share code.`

## Approving a download

A download never starts without the owner's say-so. When someone asks for a file, the owner sees:

```
Alex wants to get your file (world.zip). [Agree] [Deny]
```

The requester waits for the answer. While waiting the chat shows `Waiting for Alex's agree...`. If the owner clicks `[Deny]`, the requester gets `Alex declined to send you world.zip.`. If there is no answer for 3 minutes, the requester gets `Alex didn't respond to your request for world.zip.` and can ask again later.

`/sharefiles allow <player> <file>` pre-authorizes that player, so later requests go straight through. `/sharefiles deny <player> <file>` blocks that player; the same command also cuts any ongoing transfer from them. The decision is per player and per file, and it lasts until the game closes.

While a transfer runs, the sender sees:

```
Alex is getting world.zip from you.[Deny]
```

`[Deny]` aborts that transfer on the spot. The share and its code stay alive, so anyone else can still fetch the file.

## Queue

Downloads run one at a time in the order they were requested. Every entry keeps its number until the queue empties, so a finished job leaves a gap instead of shifting the rest.

```
3. Alex : 3.zip  waiting
2. Bob  : 2.zip  waiting
1. Steve: 1.zip  getting
```

The action bar shows the running job, and on a queue the rank and the total count:

```
tiny1.iso  206MB/2.7GB  12MB/s  13%
tiny1.iso  206MB/2.7GB  12MB/s  13%  1-3
```

## HUD keys

| Key | Action |
| --- | --- |
| F7 | Toggle whether the download HUD stays on screen (on by default, saved to the config) |
| F8 | Hold to peek at the HUD while F7 has it turned off; has no effect while F7 keeps the HUD on |

Both bindings are listed under Share Files in the vanilla controls menu.

## Tab completion

| Where | Offered |
| --- | --- |
| after `pause`, `resume`, `cancel` | `@a`, `@task`, online players except yourself |
| after a player name | `in:<file>` of what you pull from that player |
| after `@task` | entry numbers |
| after `@a` | nothing |

## Inviting a player

`/sharefiles tell Bob` sends a private message built from your newest share:

```
[Bob -> me] MCQMH wants to share world.zip with you. Code: UBU0E-ZYBP-K867-2NHM
```

When the recipient runs this mod, the line is replaced by a green clickable one and the code is hidden:

```
[Bob -> me] MCQMH wants to share world.zip with you.[Agree]
```

Clicking `[Agree]` starts the request. It does not skip the approval: the owner still sees the agree prompt before bytes move. Without the mod the raw line is still readable and the code can be copied by hand. The message travels through vanilla `/msg`, so any server that allows private messages works.

## Pausing and cancelling

Pausing applies only to what you pull: `pause @a` freezes every download and leaves your own shares untouched. A share stays published as long as the game runs; sharing the same path again just prints the same code.

A paused download keeps its `.part` and resumes with `resume`. Cancelling deletes the `.part`. When a sender goes away mid-transfer the receiver prints `MCQMH cancelled the share of world.zip.` and drops the partial file.

Nothing here can reach another player. A share lives in your own `shares.json`, a download lives in your own memory, and the mod sends no packets of its own.

## Protocol

`GET /ping` answers `sharefiles/1`. `HEAD|GET /fs/<id>` returns `X-File-Name`, `X-File-Size` and `X-Owner`, supports `Range: bytes=<start>-` for resume. Responses: 200/206 once agreed, 403 when denied, 404 once the file is no longer served, 425 while the owner has not answered, 503 when the share is paused. Every response closes the connection.

A share code is 20 Crockford Base32 characters carrying 96 bits: version, IPv4, port, file id and a checksum. It is self-contained, so `get` needs nothing but the code.

## Building

```
cd versions/26.4.1
gradle build
```

Minecraft 26.x ships deobfuscated, so these projects use the no-remap Loom plugin and need no mappings. Shared code sits in `common/java`, the handful of version-specific calls in `compat/g26/java`, and each `versions/<mc>` project points its source sets at both.

## Notes

- Client side only. Works in single player, on LAN and on any server.
- Author: MCQMH. License: MIT.
