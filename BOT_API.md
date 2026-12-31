# Notify Bot API

Available on both Cloudflare Worker and Node.js deployments.

## Authentication

The room owner creates a bot using their existing session token:

```http
POST /bots
Authorization: Bearer <owner-session-token>
Content-Type: application/json

{"name":"Support Bot"}
```

The response contains a one-time `token`. Keep it secret. The server stores only its SHA-256 hash.

Revoke it with the owner session:

```http
POST /bots/revoke
Authorization: Bearer <owner-session-token>
Content-Type: application/json

{"token":"<bot-token>"}
```

Use `Authorization: Bearer <bot-token>` for the endpoints below.

## Send text

`POST /api/bot/messages`

```json
{"text":"Hello from the bot","quoted":"<message-id>"}
```

Returns `201` with the created message. Text is limited to 4,000 characters. Set `quoted` (or `quote`) to a visible message ID to reply to it.

## Typing

`POST /api/bot/typing`

```json
{"active":true}
```

The indicator expires after 3.5 seconds. Send `{"active":false}` to clear it sooner.

## Edit own message

`POST /api/bot/edit`

```json
{"id":"<message-id>","text":"Updated message"}
```

Bots can edit only their own text messages.

## Send image, audio, video, or file

For a direct Buffer-style request, use `POST /api/bot/media` with JSON:

```json
{
  "fileName": "photo.jpg",
  "mimetype": "image/jpeg",
  "buffer": {"type":"Buffer","data":[255,216,255]},
  "caption": "Optional caption",
  "quoted": "<message-id>"
}
```

The `buffer` field accepts either Node.js Buffer JSON (`{ "type": "Buffer", "data": [...] }`) or a Base64 string (a data URL is also accepted). The decoded file limit is 24 MiB. Optional `caption`, `album`, and `quoted` fields are supported. `quoted` (or `quote`) must identify a visible message in the room.

Alternatively, use the existing chunked upload endpoint with the bot token:

`POST /file`

Required headers:
- `Authorization: Bearer <bot-token>`
- `X-Upload: <32-character lowercase hex upload id>`
- `X-Offset: <byte offset>`
- `X-Size: <total file size>`
- `X-File-Name: <file name>`\n- `X-Quote: <visible message id>` (optional; attaches the uploaded media as a reply)
- `Content-Type: <media MIME type>`

Chunks may be up to 512 KiB. Every non-final chunk must be a multiple of 256 KiB. After the final chunk, call:

`POST /api/bot/media/finish`

```json
{"upload":"<upload-id>"}
```

Supported MIME types and room size limits follow the existing Notify upload implementation.

## Listen for new messages

Long-poll:

`GET /api/bot/events?after=<sequence>`

Pass the bot token in the Authorization header. The request waits up to 20 seconds if no newer message exists and returns up to 100 new messages:

```json
{
  "events": [
    {"type":"message.new","message":{"id":"...","seq":12,"text":"Hi"}}
  ],
  "cursor": 12
}
```

Start with `after=0`, then use the returned cursor for the next request. Retry after network errors.

The event stream currently emits new-message events. Edits and deletions are not separate event types yet. Bots are non-admin room participants and cannot administer the room or edit other participants' messages.
