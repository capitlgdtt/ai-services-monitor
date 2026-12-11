"""Restore or prune the workflow's rolling PostgreSQL checkpoint artifacts."""
import argparse
import hashlib
import io
import json
import os
import time
import urllib.request
from urllib.parse import urlparse
import zipfile
from pathlib import Path

NAME = "monitor-history-"

class ArtifactRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected and urlparse(req.full_url).netloc != urlparse(newurl).netloc:
            redirected.remove_header("Authorization")
        return redirected

OPENER = urllib.request.build_opener(ArtifactRedirect())

def api(path, method="GET"):
    req = urllib.request.Request("https://api.github.com/repos/" + os.environ["GITHUB_REPOSITORY"] + path,
                                 headers={"Authorization": "Bearer " + os.environ["GH_TOKEN"],
                                          "Accept": "application/vnd.github+json", "User-Agent": "monitor-state"},
                                 method=method)
    return OPENER.open(req, timeout=60)

def artifacts():
    records = []
    page = 1
    while True:
        with api(f"/actions/artifacts?per_page=100&page={page}") as stream:
            chunk = json.load(stream)["artifacts"]
        records.extend(row for row in chunk if row["name"].startswith(NAME))
        if len(chunk) < 100:
            return sorted(records, key=lambda row: row["id"], reverse=True)
        page += 1

def restore():
    records = artifacts()
    active = [row for row in records if not row["expired"]]
    if records and not active:
        raise RuntimeError("History artifacts have expired. Recover a backup before collecting again.")
    if not active:
        # Distinguish an initial run from lost history after artifact deletion.
        with api("/actions/workflows/collect.yml/runs?status=success&per_page=1") as stream:
            previous = json.load(stream)["total_count"]
        if previous:
            raise RuntimeError("A prior successful run exists but its history is missing.")
        print("Initial run: seed from committed dataset.")
        return
    selected = active[0]
    with api(f"/actions/artifacts/{selected['id']}/zip") as stream:
        archive = stream.read()
    with zipfile.ZipFile(io.BytesIO(archive)) as bundle:
        checkpoint = bundle.read("history.dump")
        checksum = bundle.read("history.sha256").decode().split()[0]
        manifest = bundle.read("collection-state.json") if "collection-state.json" in bundle.namelist() else None
        if manifest is not None:
            state_checksum = bundle.read("collection-state.sha256").decode().split()[0]
            if hashlib.sha256(manifest).hexdigest() != state_checksum:
                raise RuntimeError("Collection state checksum mismatch")
    if hashlib.sha256(checkpoint).hexdigest() != checksum:
        raise RuntimeError("Checkpoint checksum mismatch")
    dest = Path("build/runner-state")
    dest.mkdir(parents=True, exist_ok=True)
    (dest / "history.dump").write_bytes(checkpoint)
    if manifest is not None:
        (dest / "collection-state.json").write_bytes(manifest)
    if run := selected.get("workflow_run"):
        (dest / "restored-run-id").write_text(str(run["id"]), encoding="utf-8")
    print("Restored checkpoint from", selected["name"])

def prune(current):
    for attempt in range(4):
        records = [row for row in artifacts() if not row["expired"]]
        if any(row["name"] == current for row in records):
            break
        if attempt < 3:
            time.sleep(5)
    else:
        print("::warning::New checkpoint is not yet visible in the artifact index; previous checkpoints retained.")
        return
    for row in records[2:]:
        with api(f"/actions/artifacts/{row['id']}", "DELETE"):
            pass
    print("Kept two most recent database checkpoints.")

if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["restore", "prune"])
    parser.add_argument("--current")
    args = parser.parse_args()
    if args.command == "restore":
        restore()
    else:
        if not args.current:
            parser.error("--current is required")
        prune(args.current)
