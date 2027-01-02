# Sync a Tabletka journal

One server holds **one private journal**. Pair your phones and tablets to the same server.
Use its web page to read the journal from a computer or any other browser. Each installation
can still log and edit entries without a connection.

Sync starts **off**. Before connecting devices with existing history, save an encrypted
backup from each device in **Settings → Backup, import & cleanup**.

## Start the server

Install Docker with the Compose plugin on a machine you control. From the root of a Tabletka
checkout, create a private configuration file once. These commands leave an existing file alone.

```sh
umask 077
if [ ! -e .env ]; then
  {
    echo "TABLETKA_AUTH_TOKEN=$(openssl rand -hex 32)"
    echo "TABLETKA_VIEW_TOKEN=$(openssl rand -hex 32)"
  } > .env
fi
docker compose up -d --build
docker compose ps
```

Wait for **healthy**. Open [http://127.0.0.1:8090/](http://127.0.0.1:8090/) on the server
machine to see the sign-in page. The web app, API and SQLite storage run in one container.
The named `journal` volume persists across rebuilds and restarts.

Keep `.env` private. Use a password manager to transfer the tokens.

| Setting | How to use it |
| --- | --- |
| `TABLETKA_AUTH_TOKEN` | Required. Paste into Tabletka on each phone. It grants full read and write access. |
| `TABLETKA_VIEW_TOKEN` | Optional. Use this separate token in the browser for read-only access. The full token also works there. |
| `TABLETKA_BIND` | Defaults to `127.0.0.1`. Choose the server's private IP only when you want a direct connection on that network. |
| `TABLETKA_PORT` | Defaults to `8090`. Change the host port if it is already taken. |

Use independent random tokens of 32–256 printable ASCII characters without spaces.
To revoke a token, replace it in `.env`, run `docker compose up -d`, and reconnect affected
devices. Anyone with a token can access this journal. For a different person's journal,
use a separate Compose project, volume, port and tokens.

## Reach it from another device

The default listener is accessible only on the server computer. On a phone, `127.0.0.1`
would point back to the phone.

**Recommended** — run a TLS reverse proxy on the server. For example, with a domain you
control and Caddy on the host, proxy the whole site, including `/v1/`, to the loopback port.

```caddyfile
journal.example.com {
    reverse_proxy 127.0.0.1:8090
}
```

Use your real host name and a certificate trusted by the phone. Preserve the Authorization
header, disable request body and credential logging, and allow requests up to 16 MiB. If you
host the app under a path such as `/tabletka/`, strip the prefix at the proxy and use the
same path with its trailing slash on each device. Enter the final HTTPS address directly.
The app refuses redirects.

**Private network** — for a trusted LAN or private VPN, set `TABLETKA_BIND` in `.env` to
the server's private IP, for example `192.168.1.20`, then run `docker compose up -d`.
Connect to `http://192.168.1.20:8090/` from a phone on that network. Android may ask
for local network access. Tabletka asks you to confirm before sending even a test request
over plain HTTP. HTTP exposes the token and records to network observers. A private IP
can also belong to another machine when you switch Wi-Fi networks. Use HTTPS or a trusted
VPN with automatic sync. Keep the direct HTTP port off the public internet.

## Connect Tabletka

1. Open your **Personal** profile. Go to **Settings → Journal sync**.
2. Enter the server address and paste the full sync token. **Test connection** checks
   access without sending your journal.
3. Review the sharing details and tap **Connect & sync**. Pair each additional device
   with the same address and full token. You can start with an empty journal on a new phone.
4. Check the last sync time. Tap **Sync now** at any time. **Automatic sync** checks after
   edits, when opening the app, approximately every 20 seconds while open and periodically
   in the background. Android controls the background timing and may defer work.

Tap **Open web dashboard** on this screen or visit the same URL in a browser. Sign in with the
view token. You can search sessions by title, substance, brand, tag or note, open a session
to see doses and observations, and follow the current session graph. Drag on the graph
or focus it with Tab and use the arrow keys to inspect the estimates. Press Escape to
return to the current time. The dashboard checks
for changes every 20 seconds while visible. It displays local times in the browser's time
zone. Signing out or reloading removes the token from the page. The page does not save the
token to cookies or browser storage.

**Not medical advice.** The graph, phases and remaining amounts are estimates from the
last syncing device. Check the timestamp, especially when your phones are offline.
The graph's time marker and phase labels follow the clock. Amounts refresh when a device
provides a new estimate. Local model preferences can affect estimates.

![Tabletka dashboard with a sample current session and four entries in the session history](images/web-dashboard.png)

## What moves between devices

- The Personal journal's doses, including logged routine doses and Sustenance imports,
  session links, titles, notes, check-ins, custom substances and custom units.
- Each device keeps its own other profiles, decoy journal, body settings, PINs, notification
  settings, schedules, inventory, labs, search history, favourites and backup files.
- A new connection merges records by stable ID. Different entries are kept, even when
  their timestamps match. Importing the same CSV independently can create different IDs.
- Normal edits and deletions propagate on the next sync. An import that replaces the
  journal, a snapshot restore, or a bulk cleanup can change other connected copies too.
  **Disconnect** first to make changes that should stay on one device.
- If both devices edit the same record offline, the first version saved to the server wins.
  A deletion wins over an edit. Tabletka saves a local recovery snapshot before resolving
  a conflict. Look under **Backup, import & cleanup** to review available snapshots.
- Disconnecting removes the saved token from that device and leaves both copies in place.
  Reconnecting starts a new merge. Deleting entries only while disconnected may cause
  those entries to return from the server when you reconnect.

## Care for the server

The server needs to read the journal to display it. Its SQLite files contain readable
personal data. Limit access to the host, volume, proxy and backups. Use encrypted storage.
The phone's app lock protects the app on that phone. It does not lock the browser or server.
Android protects the stored sync token with a key in Android Keystore.

Keep independent encrypted backups. For a consistent server backup, stop the service,
copy the entire `/data` directory to protected storage, then start the service again.

```sh
docker compose stop tabletka
docker compose cp tabletka:/data ./tabletka-backup
docker compose start tabletka
```

To upgrade, update your source checkout and run `docker compose up -d --build`.
Avoid `docker compose down -v` unless you intend to erase the server volume.
If the server identity changes or the phone sees a lower journal revision, sync stops.
Check the address, volume and backup before disconnecting and reconnecting.

The server accepts a maximum 16 MiB sync request and a 1 MiB individual record.
It keeps deleted record IDs so an older device cannot silently bring back removed entries.
A journal exceeding the size limit stays on the device and reports a sync error.

## Development checks

```sh
cd server
go test ./...
go test -race ./...
go vet ./...
```

The public `GET /health` endpoint contains no journal information. Authenticated
`GET /v1/ping` checks the journal identity and revision. `GET /v1/sync?since=N`
returns changes since a committed revision. `POST /v1/sync` accepts an atomic batch
against the matching base revision, or returns HTTP 409 to trigger a fresh pull.
`GET /v1/dashboard` returns the browser projection and supports conditional requests.
The view token is accepted only for the dashboard. The interface loads its font and all
assets from the same server. The [Google Sans Flex licence](../server/web/OFL-GoogleSans.txt)
is included with the web font.
