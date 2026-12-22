"""scripts/release_upload.sh against a pretended GitHub that loses files, as the real one does."""
import hashlib
import json
import os
import subprocess
import tempfile
import unittest

SCRIPT = os.path.join(os.path.dirname(__file__), "..", "..", "scripts", "release_upload.sh")

# Stands for `gh`: the release is a folder, and the files named in "refused" fail that many times
# after their old copy is gone (--clobber deletes before it sends).
GH = r'''#!/usr/bin/env python3
import hashlib, json, os, sys
root = os.environ["FAKE_RELEASE"]
state = json.load(open(root + "/state.json"))
args = sys.argv[1:]
save = lambda: json.dump(state, open(root + "/state.json", "w"))
if args[0] == "api":
    if "/assets" in " ".join(args):
        for name in sorted(os.listdir(root + "/files")):
            print(name, "sha256:" + hashlib.sha256(open(root + "/files/" + name, "rb").read()).hexdigest())
    else:
        print(1)
elif args[:2] == ["release", "upload"]:
    failed = False
    for path in args[args.index("--") + 1:]:
        name = os.path.basename(path)
        state["sent"].append(name)
        target = root + "/files/" + name
        if os.path.exists(target):
            os.remove(target)
        if state["refused"].get(name, 0) > 0:
            state["refused"][name] -= 1
            failed = True
            break
        open(target, "wb").write(open(path, "rb").read())
    save()
    if failed:
        sys.exit("HTTP 502: Server Error")
'''


class ReleaseUpload(unittest.TestCase):
    def setUp(self):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = tmp.name
        for folder in ("bin", "files", "out"):
            os.mkdir(os.path.join(self.root, folder))
        for name, text in (("gh", GH), ("sleep", "#!/bin/sh\n")):
            path = os.path.join(self.root, "bin", name)
            with open(path, "w", encoding="utf-8") as f:
                f.write(text)
            os.chmod(path, 0o755)

    def upload(self, count, refused=None, online=None):
        paths = []
        for k in range(count):
            paths.append(os.path.join(self.root, "out", f"roads_{k}.json.gz"))
            with open(paths[-1], "w", encoding="utf-8") as f:
                f.write(f"tuile {k}")
        for name, text in (online or {}).items():
            with open(os.path.join(self.root, "files", name), "w", encoding="utf-8") as f:
                f.write(text)
        with open(os.path.join(self.root, "state.json"), "w", encoding="utf-8") as f:
            json.dump({"refused": refused or {}, "sent": []}, f)
        env = {**os.environ, "FAKE_RELEASE": self.root, "PATH": os.path.join(self.root, "bin") + os.pathsep + os.environ["PATH"]}
        run = subprocess.run(["bash", SCRIPT, "data", *paths], env=env, capture_output=True, text=True, timeout=120)
        with open(os.path.join(self.root, "state.json"), encoding="utf-8") as f:
            return run, json.load(f)["sent"], paths

    def online(self):
        folder = os.path.join(self.root, "files")
        return {n: hashlib.sha256(open(os.path.join(folder, n), "rb").read()).hexdigest() for n in os.listdir(folder)}

    def assert_all_there(self, paths):
        here = {os.path.basename(p): hashlib.sha256(open(p, "rb").read()).hexdigest() for p in paths}
        self.assertEqual(self.online(), here)

    def test_files_refused_once_or_twice_end_up_online(self):
        run, _, paths = self.upload(120, refused={"roads_3.json.gz": 1, "roads_77.json.gz": 2, "roads_119.json.gz": 1})
        self.assertEqual(run.returncode, 0, run.stderr)
        self.assert_all_there(paths)

    def test_what_is_already_there_is_not_sent_again(self):
        run, sent, paths = self.upload(3, online={"roads_0.json.gz": "tuile 0", "roads_1.json.gz": "vieille"})
        self.assertEqual((run.returncode, sorted(sent)), (0, ["roads_1.json.gz", "roads_2.json.gz"]))
        self.assert_all_there(paths)

    def test_a_file_that_never_arrives_fails_the_job_and_is_named(self):
        run, _, _ = self.upload(5, refused={"roads_2.json.gz": 99})
        self.assertEqual(run.returncode, 1)
        self.assertIn("::error::1 fichier(s) pas en ligne", run.stdout)
        self.assertIn("roads_2.json.gz", run.stdout)


if __name__ == "__main__":
    unittest.main()
