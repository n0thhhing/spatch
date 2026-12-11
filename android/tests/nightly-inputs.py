#!/usr/bin/env python3
"""Component changes schedule only their own nightly artifacts; no network or builds."""
import os
import shutil
import subprocess
import tempfile
from pathlib import Path

root = Path(__file__).resolve().parents[2]
with tempfile.TemporaryDirectory(prefix="spatch-nightly-test-") as temp:
    repo = Path(temp)
    def git(*args):
        return subprocess.check_output(["git", "-C", str(repo), *args], text=True).strip()
    git("init", "-q")
    git("config", "user.email", "test@example.invalid")
    git("config", "user.name", "Test")
    for name in ["crates/patcher/src/input.rs", "android/test", "tools/port/aliases.tsv", "Cargo.toml"]:
        path = repo / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("original\n")
    (repo / "tools").mkdir(parents=True, exist_ok=True)
    shutil.copy(root / "tools/nightly.sh", repo / "tools/nightly.sh")
    git("add", ".")
    git("commit", "-qm", "baseline")
    labels = repo / "labels"
    labels.write_text("")
    mock = repo / "bin"
    mock.mkdir()
    gh = mock / "gh"
    gh.write_text('#!/bin/sh\ncase "$*" in *assets*) cat "$MOCK_LABELS" ;; esac\n')
    gh.chmod(0o755)
    env = dict(os.environ, PATH=str(mock) + os.pathsep + os.environ["PATH"],
               MOCK_LABELS=str(labels), NIGHTLY_CHECK="1")
    def check(patches):
        actual = subprocess.check_output(["sh", str(repo / "tools/nightly.sh")], env=env, text=True)
        assert actual == f"patches={str(patches).lower()}\n", actual
    def published():
        tree = subprocess.check_output(["git", "-C", str(repo), "ls-tree", "-r", "HEAD", "--",
                                        "crates", "android", "Cargo.toml", "Cargo.lock"])
        patch = subprocess.check_output(["git", "hash-object", "--stdin"], input=tree).decode().strip()
        labels.write_text(f"spatch-bundle.zip\tnightly-{patch}\nspatch-orbit-template.apk\tnightly-{patch}\n")
    check(True)
    published()
    check(False)
    # A release that has the bundle but not the host template is rebuilt, so the template gets published.
    bundle_only = labels.read_text().splitlines()[0] + "\n"
    labels.write_text(bundle_only)
    check(True)
    published()
    (repo / "android/test").write_text("patch changed\n")
    git("add", "android")
    git("commit", "-qm", "patches only")
    check(True)
    published()
    (repo / "tools/port/aliases.tsv").write_text("manual port mapping\n")
    git("add", "tools/port/aliases.tsv")
    git("commit", "-qm", "porting aliases only")
    check(False)
    labels.write_text("")
    check(True)
print("PASS nightly patch identities, unchanged inputs and missing-asset repair")
