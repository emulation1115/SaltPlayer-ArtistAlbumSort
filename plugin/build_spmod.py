#!/usr/bin/env python3
"""Build the artist-album sort .spmod package.

Layout mirrors a real workshop package:
    META-INF/MANIFEST.MF            (plain Manifest-Version)
    classes/META-INF/MANIFEST.MF    (PF4J descriptor)
    classes/spw/artistalbum/*.class
"""
import os
import shutil
import subprocess
import sys
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
SPW = os.path.dirname(HERE)
JDK = os.path.join(SPW, "jdk", "jdk-25.0.5+8", "bin")
APP_JAR = os.path.join(SPW, "app.jar")

PLUGIN_ID = "spw.artistalbum"
PLUGIN_VERSION = "1.3.3"
PLUGIN_CLASS = "spw.artistalbum.MainPlugin"

DESCRIPTOR = [
    ("Manifest-Version", "1.0"),
    ("Plugin-Class", PLUGIN_CLASS),
    ("Plugin-Id", PLUGIN_ID),
    ("Plugin-Version", PLUGIN_VERSION),
    ("Plugin-Provider", "Emulation"),
    ("Plugin-Name", "艺术家·专辑排序"),
    ("Plugin-Description", "在「艺术家」排序中让同一张专辑连续排列，专辑间按发行年份或专辑名排序"),
    ("Plugin-Has-Config", "true"),
    ("Plugin-Open-Source-Url", "https://github.com/emulation1115/SaltPlayer-ArtistAlbumSort"),
    ("Plugin-Permissions", "class-transform"),
]


def fold(line: str) -> str:
    parts = []
    current = ""
    current_bytes = 0
    first = True
    for char in line:
        size = len(char.encode("utf-8"))
        room = (70 if first else 69) - current_bytes
        if current and size > room:
            parts.append(current)
            current = ""
            current_bytes = 0
            first = False
        current += char
        current_bytes += size
    if current:
        parts.append(current)
    return "\r\n".join((p if i == 0 else " " + p) for i, p in enumerate(parts))


def manifest_text(pairs) -> str:
    body = "\r\n".join(fold(f"{k}: {v}") for k, v in pairs)
    return body + "\r\n\r\n"


def run_tests(main_out: str) -> None:
    test_src = os.path.join(HERE, "test")
    if not os.path.isdir(test_src):
        print("no test/ directory, skipping")
        return
    sources = []
    for root, _dirs, files in os.walk(test_src):
        for name in files:
            if name.endswith(".java"):
                sources.append(os.path.join(root, name))
    if not sources:
        print("no test sources, skipping")
        return
    out_test = os.path.join(HERE, "out-test")
    shutil.rmtree(out_test, ignore_errors=True)
    os.makedirs(out_test)
    cmd = [os.path.join(JDK, "javac.exe"), "-encoding", "UTF-8", "-nowarn",
           "-cp", main_out, "-d", out_test] + sorted(sources)
    print("+", " ".join(cmd))
    subprocess.run(cmd, check=True)
    run = [os.path.join(JDK, "java.exe"), "-Dfile.encoding=UTF-8",
           "-cp", os.pathsep.join([out_test, main_out]), "spw.artistalbum.SortTest"]
    print("+", " ".join(run))
    subprocess.run(run, check=True)


def main() -> int:
    src = os.path.join(HERE, "src")
    out = os.path.join(HERE, "out")
    build = os.path.join(HERE, "dist")
    shutil.rmtree(out, ignore_errors=True)
    os.makedirs(out)
    os.makedirs(build, exist_ok=True)

    sources = []
    for root, _dirs, files in os.walk(src):
        for name in files:
            if name.endswith(".java"):
                sources.append(os.path.join(root, name))
    sources.sort()
    cmd = [os.path.join(JDK, "javac.exe"), "-encoding", "UTF-8", "-nowarn",
           "-cp", APP_JAR, "-d", out] + sources
    print("+", " ".join(cmd))
    subprocess.run(cmd, check=True)

    if "--test" in sys.argv[1:]:
        run_tests(out)

    target = os.path.join(build, f"plugin-{PLUGIN_ID}-{PLUGIN_VERSION}.spmod")
    if os.path.exists(target):
        os.remove(target)
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\n\r\n")
        z.writestr("classes/META-INF/MANIFEST.MF", manifest_text(DESCRIPTOR))
        for root, _dirs, files in os.walk(out):
            for name in files:
                path = os.path.join(root, name)
                arc = "classes/" + os.path.relpath(path, out).replace(os.sep, "/")
                z.write(path, arc)
        preferences = os.path.join(HERE, "preference_config.json")
        if os.path.exists(preferences):
            z.write(preferences, "classes/preference_config.json")
    print("built", target, os.path.getsize(target), "bytes")
    with zipfile.ZipFile(target) as z:
        for n in z.namelist():
            print("  ", n)
        print("--- descriptor ---")
        print(z.read("classes/META-INF/MANIFEST.MF").decode("utf-8"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
