#!/usr/bin/env python3
"""Store a GitHub Actions secret without ever printing it.

Usage:   GITHUB_TOKEN=... SECRET_VALUE=... python3 scripts/set_secret.py OWNER/REPO SECRET_NAME
The value is read from the SECRET_VALUE environment variable (never from argv, so it cannot leak into process
listings or shell history), encrypted with the repository's libsodium public key (PyNaCl) and PUT to the API.
"""
import base64, json, os, sys, urllib.request

def api(method, url, token, body=None):
    req = urllib.request.Request(url, method=method, data=json.dumps(body).encode() if body else None, headers={
        "Authorization": f"Bearer {token}", "Accept": "application/vnd.github+json", "Content-Type": "application/json"})
    with urllib.request.urlopen(req) as r:
        raw = r.read()
        return r.status, (json.loads(raw) if raw else {})

def main() -> int:
    repo, name = sys.argv[1], sys.argv[2]
    token, value = os.environ["GITHUB_TOKEN"], os.environ["SECRET_VALUE"]
    from nacl import encoding, public  # pip install pynacl
    _, key = api("GET", f"https://api.github.com/repos/{repo}/actions/secrets/public-key", token)
    sealed = public.SealedBox(public.PublicKey(key["key"].encode(), encoding.Base64Encoder())).encrypt(value.encode())
    status, _ = api("PUT", f"https://api.github.com/repos/{repo}/actions/secrets/{name}", token,
                    {"encrypted_value": base64.b64encode(sealed).decode(), "key_id": key["key_id"]})
    print(f"secret {name} on {repo}: HTTP {status}")  # 201 created, 204 updated
    return 0

if __name__ == "__main__":
    raise SystemExit(main())
