# FileShare

Share a file with the player you are playing with by sending a share code in chat.

`/fileshare share <path>` publishes one file from your own disk over a local port and prints a code like `UBU0E-ZYBP-K867-2NHM`. The other side runs `/fileshare get <code>` and the file streams straight from your machine to theirs. Nothing is uploaded anywhere in between, and the file never leaves its folder.

Supported Minecraft versions: **26.1, 26.1.1, 26.1.2, 26.2, 26.3, 26.4, 26.4.1** — one jar per release, pick the one matching your game version.

## Commands

| Command | Description |
| --- | --- |
| `/fileshare share <path>` | Publish a file and print its share code. Click the code to copy it |
| `/fileshare tell <player> [file]` | Send an invite over private message. Without a file, the newest share is used |
| `/fileshare get <code> [dir]` | Download by code. Defaults to `.minecraft/fileshare` |
| `/fileshare task <pause\|resume\|stop> out:<file>` | Control one of your own shares |
| `/fileshare task <pause\|resume\|stop> <player> in:<file>` | Control one of your own downloads |
| `/fileshare pause` / `resume` / `stop` | The same three actions on everything at once |
| `/fileshare status` | Port, advertised address, router mapping, every local address |
| `/fileshare ip <address>` / `ip auto` | Pin or release the advertised address |

Paths may start with `~/` or be relative to `.minecraft`. Paths with spaces need no quotes. One file can be up to 10 GB. An unknown code answers with a red bold `Invalid share code.`

## Tasks

A task names one file and the side it sits on:

```
out:world.zip                 a file I publish
Xiaoming in:world.zip         a file I am downloading from Xiaoming
```

Tab completes every step: a bare `task pause ` offers `out:` plus the names of online players, `out:` lists the files you publish, and after `<player> in:` only the files you are pulling from that player are offered. `*` and `?` work in both.

`out:` needs no name because only you can own a share on your own machine. `in:` does, because you may be pulling two files of the same name from two players at once.

```
/fileshare task pause  out:world.zip           stop serving it, the code answers 503
/fileshare task resume out:world.zip           serve it again
/fileshare task stop   out:world.zip           unpublish, the code dies
/fileshare task pause  Xiaoming in:world.zip   stop my download, keep the .part
/fileshare task resume Xiaoming in:world.zip   continue from where it stopped
/fileshare task stop   Xiaoming in:world.zip   cancel it and delete the .part
```

Pausing a share aborts a transfer already running: the receiver prints `MCQMH paused the share.` and keeps what it has, so the same `get` continues later. Stopping it makes the receiver print `MCQMH cancelled the share.` and delete its partial file.

Nothing here can reach another player. A share lives in your own `shares.json`, a download lives in your own memory, and the mod sends no packets of its own.

## Inviting a player

`/fileshare tell Bob` sends a private message built from your newest share. The code travels inside the text but is not shown, so the recipient sees:

```
[Bob -> me] MCQMH want to share world.zip with you.[Agree]
```

`[Agree]` is green and clickable. Clicking it runs `/fileshare get <code>`, so the download starts without copying anything.

The message goes through vanilla `/msg`, so it works on any server that allows private messages. If the recipient does not have the mod, the code is still recoverable from the raw text.

## No configuration

At startup the mod picks the address most likely to be reachable by whoever you play with: the address the game link actually uses, then a virtual adapter (EasyTier, Terracotta, Tailscale, ZeroTier, Radmin, Hamachi, WireGuard, TUN/TAP), then a UPnP router mapping, then the default route. If the pick is still wrong, `/fileshare ip 172.28.16.1` pins it and re-codes every published file.

## Protocol

`GET /ping` answers `fileshare/1`. `HEAD|GET /fs/<id>` returns `X-File-Name`, `X-File-Size` and `X-Owner`, supports `Range: bytes=<start>-` for resume, answers 503 while paused and 404 once unpublished. Every response closes the connection.

A share code is 20 Crockford Base32 characters carrying 96 bits: version, IPv4, port, file id, plus a checksum. It is self-contained, so `get` needs nothing but the code.

## Layout

```
common/java        code shared by every game version
compat/g26         the one place that touches version-specific API
versions/<game>    a standalone Gradle project per Minecraft version
```

`versions/<game>` pulls `../../common/java` and `../../compat/g26/java` into its source set, so a version only carries its build script and its `fabric.mod.json`:

```
cd versions/26.4.1
gradle build          # build/libs/fileshare-1.0.1+26.4.1.jar
```

Minecraft 26.x ships deobfuscated, so these projects use the no-remap Loom plugin and need no mappings. Every version requires Java 25 and Fabric API.

## Notes

- Client side only. Works in single player, on LAN and on any server.
- Author: MCQMH. License: MIT.
