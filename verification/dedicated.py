"""Exercise the release JAR on an isolated NeoForge 21.1.268 dedicated server."""
import argparse
import gzip
import json
from pathlib import Path
import queue
import re
import shutil
import subprocess
import threading
import time


class Console:
    def __init__(self, work, java, run):
        self.lines = queue.Queue()
        self.log = (work / f"console-{run}.log").open("w")
        self.process = subprocess.Popen(
            [java, "-Xmx1536m", "-Dterminal.jline=false", "-Dterminal.ansi=false",
             "@libraries/net/neoforged/neoforge/21.1.268/unix_args.txt", "--nogui"],
            cwd=work, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            text=True, bufsize=1)
        self.reader = threading.Thread(target=self.read)
        self.reader.start()
        try:
            self.wait("Done (")
        except BaseException:
            self.stop()
            raise

    def read(self):
        for line in self.process.stdout:
            self.log.write(line)
            self.log.flush()
            self.lines.put(line)
        self.lines.put(None)

    def command(self, cmd):
        self.process.stdin.write(cmd + "\n")
        self.process.stdin.flush()

    def wait(self, message):
        deadline = time.monotonic() + 120
        while True:
            line = self.lines.get(timeout=max(0, deadline-time.monotonic()))
            if line is None:
                raise RuntimeError(f"Server exited waiting for {message}")
            if "/ERROR]" in line or "/FATAL]" in line:
                raise RuntimeError(line)
            if message in line:
                print(line.strip(), flush=True)
                return

    def stop(self):
        if self.process.poll() is None:
            self.command("stop")
        self.process.wait(timeout=90)
        self.reader.join()
        self.log.close()
        assert self.process.returncode == 0
        output = Path(self.log.name).read_text()
        assert "All dimensions are saved" in output
        assert not re.search(r"/(?:ERROR|FATAL)\]", output), self.log.name


# These coordinates come directly from X-fastest 1.8 Blocks/Data arrays and constructor offsets.
CASES = [
    ("blockhouse", 0, [("-5 160 -7", "cobblestone"), ("-1 161 -7", "oak_planks")]),
    ("transportroad1eastwest", 32, [("17 160 -15", "stone"), ("17 160 -11", "glowstone")]),
    ("blockgianttree", 64, [("56 160 -10", "oak_log[axis=y]")]),
    ("publichospitalsmallwest", 96, [("84 161 -13", "light_gray_wool"), ("84 161 -12", "quartz_block")]),
    ("transporthighway2eastwest", 144, [("113 161 -17", "stone"), ("113 167 -30", "glowstone")]),
]


def assert_world(server, condition, label):
    server.command(f"execute {condition} run say IMSM_PASS {label}")
    server.wait("IMSM_PASS " + label)


def run(args):
    work = args.work.resolve()
    work.mkdir(parents=True, exist_ok=True)
    if any(work.iterdir()):
        raise ValueError("The test directory must be empty.")
    install = args.install.resolve()
    shutil.copyfile(install / "eula.txt", work / "eula.txt")
    (work / "libraries").symlink_to(install / "libraries", target_is_directory=True)
    (work / "mods").mkdir()
    shutil.copy(args.jar, work / "mods")
    flat = {"layers": [{"block": "minecraft:bedrock", "height": 1}], "biome": "minecraft:plains"}
    (work / "server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=0\nlevel-type=minecraft:flat\n"
        "generate-structures=false\nview-distance=3\nsimulation-distance=3\n"
        f"generator-settings={json.dumps(flat)}\n")
    server = Console(work, args.java, 1)
    try:
        server.command("forceload add -16 -32 159 15")
        server.command("forceload add 192 0")
        server.command("setblock 192 160 0 minekraft_imsm:blockhouse")
        server.command("setblock 193 160 0 minekraft_imsm:blockcloud{Rows:2,Stride:64,Seed:12345L}")
        for name, x, probes in CASES:
            server.command(f"imsm generate {name} {x} 160 0")
            server.wait("Completed " + name)
            for pos, state in probes:
                assert_world(server, f"if block {pos} {state}", name + " " + pos)
        assert_world(server, 'if block -3 160 0 chest[facing=north] if data block -3 160 0 Items[{id:"minecraft:mushroom_stew",Slot:5b}]', "house chest inventory")
        server.command("imsm undo")
        server.wait("Completed removal of transporthighway2eastwest")
        assert_world(server, "if block 113 161 -17 air if block 113 167 -30 air if block -5 160 -7 cobblestone", "highway undo preserved house")
        server.command("imsm generate transporthighway2eastwest 144 160 0")
        server.wait("Activated transporthighway2eastwest")
        time.sleep(.10)
    finally:
        server.stop()

    # The dimension's SavedData contains a byte array of JSON for each owner.
    raw = gzip.decompress((work / "world/data/minekraft_imsm.dat").read_bytes())
    text = raw[raw.index(b'{"uuid"'):].decode("utf-8", errors="replace")
    owner, _ = json.JSONDecoder().raw_decode(text)
    job, = owner["builds"]
    assert job["name"] == "transporthighway2eastwest" and 0 < job["cursor"] <= job["limit"]
    print("CHECKPOINT", job["phase"], job["cursor"], flush=True)
    server = Console(work, args.java, 2)
    try:
        server.wait("Completed transporthighway2eastwest")
        assert_world(server, "if block 113 161 -17 stone if block 113 167 -30 glowstone", "resumed build")
        assert_world(server, "if block 192 160 0 minekraft_imsm:blockhouse if block 187 160 -7 air", "migrated generator still pending after restart")
        assert_world(server, "if block 193 160 0 minekraft_imsm:blockcloud if data block 193 160 0 {Rows:2,Stride:64,Seed:12345L}", "cloud plan persisted across restart")
        server.command("imsm undo")
        server.wait("Completed removal of transporthighway2eastwest")
        assert_world(server, "if block 113 161 -17 air if block 113 167 -30 air", "resumed undo")
    finally:
        server.stop()
    print("IMSM_DEDICATED_OK")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--install", type=Path, required=True, help="NeoForge installation with an accepted eula.txt")
    parser.add_argument("--work", type=Path, required=True, help="Empty test directory")
    parser.add_argument("--jar", type=Path, required=True)
    parser.add_argument("--java", default="java")
    run(parser.parse_args())
