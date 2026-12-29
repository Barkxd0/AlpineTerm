"""Check ChatRunner's actual shell invocation against an OpenCode stand-in."""
import json
import pathlib
import re
import subprocess
import tempfile

source = pathlib.Path(__file__).resolve().parents[1] / "src/dev/aiwolfie/alpineterm/ChatRunner.java"
code = source.read_text()
script = json.loads(re.search(r'"/bin/sh", "-c", (".*?"), "chat", dir', code).group(1))
assert '"--dir"' not in code
with tempfile.TemporaryDirectory() as tmp:
    folder = pathlib.Path(tmp) / "Project's $HOME; echo test"
    folder.mkdir()
    command = pathlib.Path(tmp) / "opencode"
    command.write_text('#!/bin/sh\npwd\nprintf "%s\\n" "$@"\n')
    command.chmod(0o700)
    args = ["run", "--format", "json", "--file", "two words.jpg", "--", '$(echo wrong) "$HOME"; hi']
    def launch(path):
        return subprocess.run(["/bin/sh", "-c", script, "chat", path, command, *args],
                              capture_output=True, text=True)
    result = launch(folder)
    assert result.returncode == 0 and result.stdout.splitlines() == [str(folder), *args]
    missing = launch(folder / "missing")
    assert missing.returncode != 0 and not missing.stdout
print("Chat project and argument checks passed")
