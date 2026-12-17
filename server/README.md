# CodeHub server

The server does **one job**: online code suggestions. That keeps the app small, because the word lists and Jedi (for Python) live here instead of inside the APK.

| Endpoint | What it does |
|---|---|
| `POST /complete` | Suggestions for the language of the open file. Python uses [Jedi](https://github.com/davidhalter/jedi); HTML, CSS, JavaScript and SQL use word lists plus the names in your own code |
| `GET /health` | Used by the app's *Settings → Online → Test connection* |

**The server never runs anyone's code.** It only reads the text it is sent and answers with a list of words. Python, SQL and the HTML/CSS/JavaScript preview all run on the phone, and the app still works (with a small built-in suggestion list) when the server is down or the phone is offline.

## 1. Try it on your computer

```bash
cd server
pip install jedi          # optional but recommended (Python suggestions)
python app.py             # Python 3.9+  ->  http://localhost:8080/health
python -m unittest discover -s tests
```

## 2. Put it online (Docker)

```bash
docker build -t codehub-server .
docker run -p 8080:8080 -e CODEHUB_KEY=choose-a-long-secret codehub-server
```

Any host that runs a Docker image works (a small VPS, Render, Railway, Fly.io, Google Cloud Run, ...). On Render: *New → Web Service → connect this repository → Root Directory `server` → Runtime Docker*. Free plans usually put the server to sleep when nobody uses it, so the first suggestion after a pause can take up to a minute. The app then simply uses its offline word list until the server answers.

## 3. Tell the app where the server is

* **For everyone who installs your APK:** in the GitHub repository open *Settings → Secrets and variables → Actions → Variables → New repository variable*, name `CODEHUB_SERVER`, value `https://your-server.example.com`. The next build has it built in.
* **For one phone:** *Settings → Online → Server address* (and *Access key* if you set `CODEHUB_KEY`).

Use `https://` addresses. Android blocks plain `http://` for apps.

## Settings (environment variables)

| Variable | Default | Meaning |
|---|---|---|
| `PORT` | 8080 | Port to listen on |
| `CODEHUB_KEY` | *(none)* | If set, the app must send it (header `X-CodeHub-Key`). A key inside a public APK can be extracted, so it only keeps casual visitors out |
| `CODEHUB_TRUST_PROXY` | 1 | Read the visitor's address from `X-Forwarded-For` (needed behind Render/Cloud Run/etc. for the rate limit) |

## Privacy and safety

* Code is processed in memory and **never written to disk or to a log**.
* Each visitor is rate limited (a short burst, then 20 requests per second).
* The Docker image runs as an unprivileged user.
* Requests are limited to 200 KB; the app sends at most about 15,000 characters around the cursor.
