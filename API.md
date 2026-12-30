# Account API

Base URL: `https://bindb.online/droidcore-account`. Requests and responses are JSON, at most 16 KiB for a request. Errors look like `{"error": "message"}`.

| Status | Meaning |
| --- | --- |
| 400 | Invalid or unexpected fields |
| 401 | Not signed in, or the session or device credential ended |
| 403 | Wrong password, invalid or used code, or not allowed |
| 404 | Not found, including things owned by another account |
| 409 | Conflicts with the current state |
| 429 | Too many attempts |

**Authentication.** Apps send `Authorization: Bearer <token>`. The website sends `X-DroidCore-Browser: 1` and an HttpOnly, Secure, SameSite=Strict cookie, and requests from other sites are refused. A phone enrolled in Corefind uses its own device token.

## Account

| Request | Body | Notes |
| --- | --- | --- |
| `GET /v1/health` | | No sign-in |
| `POST /v1/register` | `username`, `password`, `display_name`?, `device_label`? | Also signs in |
| `POST /v1/login` | `username`, `password`, `device_label`? | `token` for apps, cookie for the website |
| `POST /v1/logout` | | Ends this session |
| `GET /v1/me` | | Basic account fields |
| `GET /v1/profile` | | Adds the picture |
| `POST /v1/profile` | `display_name`?, `avatar_jpeg`? | JPEG in base64, at most 256×256. `null` removes it |
| `POST /v1/account/username` | `username`, `password` | Old names stay reserved |
| `POST /v1/account/password` | `current_password`, `new_password` | Ends every other session |
| `GET /v1/sessions` | | `id`, client, label, last use |
| `POST /v1/sessions/revoke` | `id`, or `others: true` | |
| `GET /v1/account/activity` | | Last 90 days |
| `GET /v1/account/export` | | Everything except credentials |
| `POST /v1/account/delete` | `username`, `password` | Permanent |

Usernames have 3 to 32 characters and passwords 12 to 128.

## Store

| Request | Body | Notes |
| --- | --- | --- |
| `GET /v1/store/terms` | | `version`, `text` |
| `GET /v1/store/status` | | Availability and active tickets |
| `POST /v1/store/activate` | `accepted: true`, `terms_version` | Shows the ticket once. 409 if one is active |
| `POST /v1/store/revoke` | | Revokes every ticket of the account |
| `GET /v1/store/keys` | | Active tickets, without their value |
| `POST /v1/store/keys/revoke` | `id`, or `all: true` | |
| `GET /repo/<file>` | | HTTP Basic, user `droidcore`, password is the ticket |
| `GET /repo/base/repo/<file>` | | Public repository, no sign-in |
| `GET /repo/dev/repo/<file>` | | Public developer repository with previews of DroidCore's own apps, no sign-in |

## Corefind, from the account

All `POST` requests here need `password`.

| Request | Body | Notes |
| --- | --- | --- |
| `GET /v1/corefind/devices` | | Status and the last command |
| `POST /v1/corefind/activation` | `password` | Website only. One-time code and QR rows |
| `POST /v1/corefind/command` | `device_id`, `action`, `password`, `release_mode`?, `contact`? | `ring`, `lock` or `end_lost`. One pending command per phone |
| `POST /v1/corefind/unlock` | `device_id`, `password`, `accept_risk: true` | One-time removal code |
| `POST /v1/corefind/remove` | `device_id`, `password` | |

A command goes from `queued` to `delivered`, then `completed` or `failed` as the phone reports it. After 10 minutes it is `expired`. `release_mode` is `account`, `phone` or `both`. `contact` has at most 160 characters.

## Corefind, from the phone

| Request | Body | Credential |
| --- | --- | --- |
| `POST /v1/corefind/enroll` | device fields, `password`, `activation_ticket`, `consent: true` | Session |
| `POST /v1/corefind/poll` | `admin`, `lost_mode_v1: true`? | Device token |
| `POST /v1/corefind/ack` | `command_id`, `success`; or `lost_id`, `phone_confirmed: true` | Device token |
| `POST /v1/corefind/unenroll` | | Device token |
| `POST /v1/corefind/consume-unlock` | `unlock_token`, `password`, `action` | Device token |

Enrollment accepts Android 10 (SDK 29) through SDK 37.

## Chat

Used by [DroidCore Messages](https://github.com/droidcore/messagecore). Contents are encrypted on the phones with Olm and Megolm, and the server never reads them. Users look like `@<account id>:droidcore`.

| Request | Body | Credential |
| --- | --- | --- |
| `POST /v1/chat/enroll` | `device`, `label` | Session. Returns the chat token once |
| `GET /v1/chat/devices` | | Session or chat token |
| `POST /v1/chat/remove` | `device` | Session or chat token |
| `POST /v1/chat/keys` | `device_keys`?, `one_time_keys`?, `fallback_keys`? | Chat token |
| `POST /v1/chat/query` | `users`, at most 5 | Chat token |
| `POST /v1/chat/claim` | `one_time_keys` | Chat token |
| `POST /v1/chat/find` | `username` or `user` | Chat token |
| `POST /v1/chat/block` | `user`, `blocked` | Chat token |
| `POST /v1/chat/send` | `id`, `type`, `messages`, `ttl`? | Chat token. Repeating an `id` sends once |
| `POST /v1/chat/sync` | `ack` | Chat token. Deletes events up to `ack`, returns the next ones |
| `POST /v1/chat/relay` | none | Chat token. A TURN sign-in for one hour, for video calls that can't connect directly. 404 when `DROIDCORE_TURN_URL` and `DROIDCORE_TURN_SECRET` aren't set |
| `POST /v1/chat/files` | Encrypted file, `application/octet-stream` | Chat token. At most 12 MiB |
| `GET /v1/chat/files/<file>` | | Chat token |

An account has at most 5 chat phones and 250 MiB of files. Undelivered events and files are deleted after 30 days. A new account password signs every chat phone out.

## Limits

| Action | Limit |
| --- | --- |
| Register | 8 per hour per client |
| Sign in | 30 per client, 8 per client and username, 100 per username, each per 5 minutes |
| Password change | 5 per 5 minutes |
| Corefind commands | 8 per 5 minutes |
| Corefind codes and enrollment | 5 per 5 minutes |
| Export | 10 per 5 minutes |
| Chat messages | 600 per 5 minutes |
| Chat searches, chat files | 60 per 5 minutes |
| Chat phones | 10 per hour |

An IPv6 client is counted per /64 network.
