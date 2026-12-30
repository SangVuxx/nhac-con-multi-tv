#!/usr/bin/env python3
"""Explicit, private production *connectivity* probe. No Firestore writes.

Creates one anonymous Auth user, checks locked Firestore using client auth,
then deletes only the user created by this invocation. Never prints keys,
tokens, UIDs, config contents, response bodies, or request URLs. Never run
in CI; use a trusted workstation and your own downloaded Android config.
"""
import argparse
import json
import re
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

PACKAGE = "vn.nhaccon.multitv.tv"
AUTH = "https://identitytoolkit.googleapis.com/v1/accounts:"
FIRESTORE = "https://firestore.googleapis.com/v1/projects/"


class ProbeError(Exception):
    pass


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def load_config(path, expected_project):
    try:
        with Path(path).open("rb") as source:
            raw = source.read(128 * 1024 + 1)
        if not 1 <= len(raw) <= 128 * 1024:
            raise ValueError()
        config = json.loads(raw)
        if "private_key" in config or config.get("type") == "service_account":
            raise ValueError()
        project = config["project_info"]["project_id"]
        sender = config["project_info"]["project_number"]
        if (project != expected_project
                or not re.fullmatch(r"[a-z][a-z0-9-]{4,28}[a-z0-9]", project)
                or not re.fullmatch(r"[0-9]{1,20}", sender)):
            raise ValueError()
        candidates = [
            c for c in config["client"]
            if c["client_info"].get("android_client_info", {}).get("package_name") == PACKAGE
        ]
        if len(candidates) != 1:
            raise ValueError()
        client = candidates[0]
        if (not re.fullmatch(r"1:" + re.escape(sender) + r":android:[a-fA-F0-9]+",
                             client["client_info"]["mobilesdk_app_id"])
                or len(client["api_key"]) != 1):
            raise ValueError()
        key = client["api_key"][0]["current_key"]
        if not re.fullmatch(r"[A-Za-z0-9_-]{20,100}", key):
            raise ValueError()
        return project, key
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        raise ProbeError("Invalid config or project/package mismatch") from None


def request(url, payload=None, token=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    body = None
    if payload is not None:
        body = json.dumps(payload).encode()
        headers["Content-Type"] = "application/json"
    req = urllib.request.Request(url, data=body, headers=headers)
    try:
        with urllib.request.build_opener(NoRedirect()).open(req, timeout=20) as response:
            data = json.loads(response.read(128 * 1024))
            if not isinstance(data, dict):
                raise ProbeError("Unexpected response format")
            return response.status, data
    except urllib.error.HTTPError as error:
        try:
            content = json.loads(error.read(128 * 1024))
        except (ValueError, OSError):
            content = {}
        return error.code, content if isinstance(content, dict) else {}
    except (OSError, ValueError):
        raise ProbeError("Connection failed or response could not be decoded") from None


def require_denied(label, response):
    status, body = response
    error = body.get("error", {})
    # A proxy 403, API disabled, unavailable database or malformed token is not
    # evidence that Firestore Security Rules denied this read.
    if (status != 403 or not isinstance(error, dict)
            or error.get("status") != "PERMISSION_DENIED"
            or error.get("message") != "Missing or insufficient permissions."):
        raise ProbeError(f"{label}: expected Firestore rules denial; got HTTP {status}")
    print(f"PASS {label}: Firestore denied read (HTTP 403).")


def run(project, key, send=request):
    query = "?" + urllib.parse.urlencode({"key": key})
    # An unguessable, uncreated document; never inspect real family or TV data.
    base = FIRESTORE + project + "/databases/(default)/documents/"
    path = base + "families/" + str(uuid.uuid4())
    require_denied("Unauthenticated", send(path))
    token = None
    created = False
    failure = None
    try:
        status, response = send(AUTH + "signUp" + query, {"returnSecureToken": True})
        if status != 200:
            raise ProbeError(f"Anonymous sign-in failed (HTTP {status})")
        created = True
        candidate = response.get("idToken")
        if isinstance(candidate, str) and candidate:
            token = candidate
        uid = response.get("localId")
        if not token or not isinstance(uid, str) or not re.fullmatch(r"[A-Za-z0-9_-]{1,128}", uid):
            raise ProbeError("Anonymous sign-in returned incomplete response")
        print("PASS Anonymous Auth: a fresh temporary account was created (HTTP 200).")
        require_denied("Unpaired anonymous TV", send(path, token=token))
        # The staged app Rules allow a TV to get its own binding even if missing.
        # Requiring denial here also confirms those Rules have not been deployed.
        require_denied("Locked TV binding", send(base + "tvBindings/" + uid, token=token))
    except ProbeError as error:
        failure = error
    finally:
        if token:
            try:
                status, _ = send(AUTH + "delete" + query, {"idToken": token})
                if status != 200:
                    raise ProbeError(f"Test account cleanup failed (HTTP {status}); inspect Auth console.")
                print("PASS Cleanup: temporary Auth account deleted (HTTP 200).")
            except ProbeError as error:
                failure = error
        elif created:
            failure = ProbeError("Test account may remain; inspect Auth console for the new anonymous account.")
    if failure:
        raise failure
    print("PASS Production connectivity + locked rules probe. No Firestore data written.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--config", required=True, type=Path)
    parser.add_argument("--project", required=True, help="Exact real Firebase project ID")
    parser.add_argument("--confirm-live", action="store_true",
                        help="Acknowledge one temporary anonymous account creation/deletion")
    args = parser.parse_args()
    if not args.confirm_live:
        parser.error("Explicit --confirm-live is required; do not run in CI")
    if args.project.startswith("demo-"):
        parser.error("Use the emulator tests for demo projects")
    try:
        project, key = load_config(args.config, args.project)
        run(project, key)
    except ProbeError as error:
        print("FAIL:", error, file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
