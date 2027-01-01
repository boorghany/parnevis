# Parnevis feedback service

The Android keyboard's feedback button (beside the toolbar arrow) opens `FeedbackActivity`, which posts
`{kind, message, userEmail?, appVersion, locale, meta, form}` to
`https://parnevis.boorghany.ir/feedback/v1/feedback` with `Origin: https://parnevis.boorghany.ir`.

It is the shared [feedback-collector](https://github.com/boorghany/feedback-collector) (one instance per project),
running on the NAIEdge server beside the other projects' collectors:

| what | where |
|---|---|
| service | `parnevis-feedback.service` (this folder) → `/etc/systemd/system/`, listens on 127.0.0.1:8802 |
| code | `/opt/parnevis-feedback/collector.py` (the same copy as the other collectors there) |
| data | `/var/lib/parnevis-feedback` (SQLite) |
| admin token | `/etc/parnevis-feedback.env` (`FB_ADMIN_TOKEN=…`, root:parnevis-feedback 0640), never in git |
| mail | new feedback is mailed to the maintainer; closing an item as `done` mails the sender a thank-you with its notes (if they gave an e-mail). Sender account `parnevis-feedback@sarvemana.ir` (send-only, on the Mana mail server), password in `/etc/parnevis-feedback-smtp` |
| nginx | `nginx-parnevis.conf` (this folder) → `/etc/nginx/sites-available/parnevis`; behind ArvanCloud, the sender's address from `ar-real-ip` |

Read the feedback on the server:

```bash
T=$(sed "s/FB_ADMIN_TOKEN=//" /etc/parnevis-feedback.env); curl -s -H "Authorization: Bearer $T" "http://127.0.0.1:8802/v1/feedback?limit=500"
```

or in a browser at `https://parnevis.boorghany.ir/feedback/admin?token=…`.
