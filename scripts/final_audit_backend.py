#!/usr/bin/env python3
"""Read-only deployment diagnostics for the GE360 Android acceptance audit."""
import argparse
import getpass
import json
import secrets
import ssl
import sys
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone

MAX_BODY = 1024 * 1024
TIMEOUT = 15


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def normalize_origin(value):
    parsed = urllib.parse.urlsplit(value.strip())
    if (parsed.scheme != "https" or not parsed.hostname or parsed.username is not None
            or parsed.password is not None or parsed.path not in ("", "/")
            or parsed.query or parsed.fragment or any(c.isspace() for c in value)):
        raise ValueError("HTTPS origin only; no credentials, path, query or fragment")
    # Accessing port also rejects malformed port values.
    if parsed.port is not None and not 1 <= parsed.port <= 65535:
        raise ValueError("Invalid port")
    return "https://" + parsed.netloc


class Client:
    def __init__(self, origin):
        self.origin = normalize_origin(origin)
        self.opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}), NoRedirect(),
            urllib.request.HTTPSHandler(context=ssl.create_default_context()))

    def get(self, path, token=None):
        headers = {"Accept": "application/json"}
        if token is not None:
            headers["Authorization"] = "Bearer " + token
        req = urllib.request.Request(self.origin + path, headers=headers, method="GET")
        try:
            with self.opener.open(req, timeout=TIMEOUT) as response:
                body = response.read(MAX_BODY + 1)
                if len(body) > MAX_BODY:
                    raise ValueError("Response exceeds limit")
                payload = json.loads(body)
                if not isinstance(payload, dict):
                    raise ValueError("Response must be a JSON object")
                return response.status, response.headers, payload
        except urllib.error.HTTPError as error:
            with error:
                return error.code, {}, {}


def protocol(headers):
    return headers.get("X-GE360-Protocol") == "2" and headers.get("X-GE360-Api-Version") == "1"


def run_audit(client, token):
    results = {}
    def check(name, path, predicate, auth=None):
        try:
            code, headers, body = client.get(path, auth)
            results[name] = "PASS" if predicate(code, headers, body) else "FAIL"
        except (OSError, ValueError, TypeError, urllib.error.URLError):
            # Do not emit exception text, URLs, response content or credentials.
            results[name] = "FAIL"
        return results[name] == "PASS"

    check("health_database", "/api/v1/health",
          lambda c, h, b: c == 200 and protocol(h) and b.get("status") == "ok" and b.get("database") == "up")
    check("readiness", "/api/v1/ready",
          lambda c, h, b: c == 200 and protocol(h) and b.get("status") == "ready" and b.get("database") == "up")

    sync = "/api/v1/sync/state"
    ai = "/api/v1/ai/status"
    invalid = secrets.token_urlsafe(32)
    # Require both endpoints to reject anonymous and invalid credentials.
    for name, path in (("sync", sync), ("ai", ai)):
        check(name + "_anonymous_denied", path, lambda c, h, b: c in (401, 403))
        check(name + "_invalid_denied", path, lambda c, h, b: c in (401, 403), invalid)

    if not all(results[k] == "PASS" for k in results if k.endswith("_denied")):
        results.update(sync_authenticated="BLOCKED", ollama_configured_model="BLOCKED")
        return results

    check("sync_authenticated", sync,
          lambda c, h, b: c == 200 and protocol(h) and isinstance(b.get("modules"), list), token)

    def ollama_ready(code, headers, body):
        model = body.get("defaultModel")
        models = body.get("models")
        return (code == 200 and protocol(headers) and body.get("provider") == "ollama"
                and body.get("enabled") is True and body.get("reachable") is True
                and isinstance(model, str) and bool(model.strip()) and isinstance(models, list)
                and any(isinstance(row, dict) and model in (row.get("name"), row.get("model"))
                        for row in models))

    check("ollama_configured_model", ai, ollama_ready, token)
    return results


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--origin", required=True, help="GE360 HTTPS origin as used by Android")
    args = parser.parse_args()
    try:
        client = Client(args.origin)
    except ValueError:
        parser.error("Provide a valid HTTPS origin without credentials or path")
    if not sys.stdin.isatty():
        parser.error("Interactive terminal required; never pass the token as a command argument")
    token = getpass.getpass("GE360 bearer token (hidden): ")
    if not token or any(ord(c) < 33 or ord(c) > 126 for c in token):
        parser.error("Invalid or missing bearer token")
    results = run_audit(client, token)
    passed = all(value == "PASS" for value in results.values())
    print(json.dumps({"utc": datetime.now(timezone.utc).isoformat(),
                      "checks": results, "status": "PASS" if passed else "FAIL",
                      "scope": "read-only connectivity and authentication; not production approval"},
                     indent=2))
    return 0 if passed else 1


if __name__ == "__main__":
    sys.exit(main())
