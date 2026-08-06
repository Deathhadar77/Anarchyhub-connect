<p align="center">
  <img src="docs/banner.png" alt="AnarchyHub Connect" width="640">
</p>

<p align="center">
  A Fabric mod that puts your <a href="https://anarchyhub.org">AnarchyHub</a> account inside Minecraft.<br>
  Press <b>H</b> to open it.
</p>

---

## What it does

Read your feed, check notifications, look up players and clans, and post — without
leaving the game.

<p align="center">
  <img src="docs/dashboard.png" alt="The dashboard, showing the feed" width="640">
</p>

Open a post to read it in full, with its comments and replies. Click a comment to reply
to that person, or use the button to comment on the post itself.

<p align="center">
  <img src="docs/thread.png" alt="A post with its comment thread" width="640">
</p>

## Features

- **Your feed, notifications and profile** — read them in game.
- **Post from Minecraft** — with your latest screenshot attached if you want.
- **Comment and reply** — click a comment to answer that person.
- **`/post <your text>` in chat** — the quickest way to say something.
- **Clans** — your clans, a roster, applications and events.
- **Search and leaderboard** — look up any player or clan.
- **Screenshots are shrunk automatically** so an attachment never gets refused for being
  too big.
- **Client-side only.** Nothing is registered on the server side, so an ordinary
  multiplayer server neither needs the mod nor can tell it is installed.

## Installing

1. Install [Fabric](https://fabricmc.net/use/installer) and
   [Fabric API](https://modrinth.com/mod/fabric-api).
2. Download the jar for your Minecraft version:

| Minecraft | Download | Needs |
|---|---|---|
| 1.21.4 – 1.21.11 | [anarchyhub-connect-1.21.4-0.1.0.jar](https://github.com/deathhadar/Anarchyhub-connect/raw/main/downloads/anarchyhub-connect-1.21.4-0.1.0.jar) | Java 21 |
| 26.1 and later | [anarchyhub-connect-26.2-0.1.0.jar](https://github.com/deathhadar/Anarchyhub-connect/raw/main/downloads/anarchyhub-connect-26.2-0.1.0.jar) | Java 25 |

3. Drop it in your `mods` folder, alongside Fabric API.

The two are not interchangeable. Minecraft 26.1 changed the game's internals so
fundamentally that no single jar can load on both. Fabric will refuse the wrong one
rather than crash.

## Connecting your account

Press **H**, open **Settings**, and set up a token.

Make one on AnarchyHub under **Settings → Security and account access → API tokens**.
Tick the permissions you want the mod to have — at minimum:

| To do this | Tick |
|---|---|
| Read your feed and profile | `me:read`, `me:feed`, `me:notifications` |
| Post | `me:posts:write` |
| Attach a screenshot | `me:media:write` |
| Comment and reply | `me:comments:write` |

The full token is shown **once**, when you create it. Paste it into the mod and it is
saved on your PC; afterwards only the short prefix is ever shown, and nothing can
recover the rest. If you lose one, make a new one.

> A token is a password. Never paste one into a screenshot, a chat, or an issue. If one
> leaks, revoke it in AnarchyHub's settings.

Your token is stored on your own machine and is only ever sent to AnarchyHub over HTTPS.
It never goes to a Minecraft server.

## Keys and commands

| | |
|---|---|
| `H` | Open the mod |
| `/post <your text>` | Post to your timeline from the chat box |
| `Esc` | Back, or close |

`/post` is handled by the mod on your own computer. It sends no chat message, so your
words go to AnarchyHub and nowhere near the server you are playing on.

## Known limits

- **Images in posts are named, not shown.** AnarchyHub converts every upload to WebP, and
  Minecraft cannot decode WebP, so an attachment is shown as a link instead.
- Posting is limited to 6 an hour and commenting to 30 an hour. Those are AnarchyHub's own
  limits, shared with the website — a token is a more convenient way to post, not a second
  allowance.

## Building

See [docs/BUILDING.md](docs/BUILDING.md).

## Licence

MIT — see [LICENSE](LICENSE).
