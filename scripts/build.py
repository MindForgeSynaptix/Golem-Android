"""Sestaví aplikaci pro Android `build/Golem-Android-<verze>.apk`.

Bez Gradlu a Android Studia: stránku složí Vite ze zdrojů Golema (submodul `golem`), zbytek udělají
přímo nástroje z Android SDK a JDK. Ty se jednou stáhnou do ~/.golem-android (jinam: GOLEM_ANDROID).

    python scripts/build.py --setup              # stáhnout nástroje (ukáže odkud a kolik, a zeptá se)
    python scripts/build.py --setup --emulator   # navíc emulátor telefonu na zkoušení
    python scripts/build.py                      # sestavit a podepsat APK
    python scripts/build.py --debug              # zkušební APK (jde zkoumat z počítače, jiný podpis)
    python scripts/build.py --install            # sestavit a nainstalovat do připojeného telefonu
    python scripts/build.py --emulator           # spustit emulátor

Podpisový klíč vznikne při prvním sestavení v ~/.golem-android/key a do repozitáře nepatří. Zálohuj
si ho: APK s jiným podpisem Android přes starší verzi nenainstaluje.

Když nástroje v ~/.golem-android nejsou, použijí se z ANDROID_HOME a JAVA_HOME (tak sestavuje GitHub).
Zdroje Golema odjinud než ze submodulu: GOLEM_SOURCE.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import secrets
import shutil
import subprocess
import sys
import urllib.request
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
GOLEM = Path(os.environ.get("GOLEM_SOURCE") or ROOT / "golem").resolve()
DESKTOP = GOLEM / "apps" / "desktop"
OUT = ROOT / "build"
TOOLS = Path(os.environ.get("GOLEM_ANDROID") or Path.home() / ".golem-android")
MIN_SDK, TARGET_SDK = 29, 36
GOOGLE = "https://dl.google.com/android/repository/"
LICENCE = "https://developer.android.com/studio/terms"

# (název, adresa, otisk, velikost v MB, kam); archiv má uvnitř jednu složku, ta se vynechá
BASE = [
    ("Java JDK 17 (Eclipse Temurin)",
     "https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_windows_hotspot_17.0.21.1_2.zip",
     "sha256:eafba0944f777abdc74d5aad16049c9b5a1275b6ce99e2939ba9f7f3e6f08c87", 191, "jdk"),
    ("Android SDK Build-Tools 36", GOOGLE + "build-tools_r36_windows.zip",
     "sha1:f16ccffd34de8790dede813a6c7d8e2c11a27b50", 58, "sdk/build-tools/36.0.0"),
    ("Android SDK Platform 36", GOOGLE + "platform-36_r02.zip",
     "sha1:2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576", 65, "sdk/platforms/android-36"),
    ("Android SDK Platform-Tools (adb)", GOOGLE + "platform-tools_r37.0.3-win.zip",
     "sha1:7fea85bc18d0480bc81d3603952d666f49496e5a", 8, "sdk/platform-tools"),
]
EMULATOR = [
    ("Android Emulator", GOOGLE + "emulator-windows_x64-16970787.zip",
     "sha1:7599293267e61ce67423f87848ff8219da09258b", 456, "sdk/emulator"),
    ("Android 16 pro emulátor (AOSP, bez služeb Google)", GOOGLE + "sys-img/android/x86_64-36_r02.zip",
     "sha1:829c076e8ff448a336097ae25a355b495ba36e2c", 844, "sdk/system-images/android-36/default/x86_64"),
]


def exe(name: str) -> str:
    return f"{name}.exe" if os.name == "nt" else name


def tools(own: str, env: str) -> Path:
    """Vlastní stažené nástroje, jinak ty z prostředí."""
    return Path(os.environ[env]) if not (TOOLS / own).is_dir() and os.environ.get(env) else TOOLS / own


JDK, SDK, AVD = tools("jdk", "JAVA_HOME"), tools("sdk", "ANDROID_HOME"), TOOLS / "avd"
BUILD_TOOLS = SDK / "build-tools" / "36.0.0"
ANDROID_JAR = SDK / "platforms" / "android-36" / "android.jar"
ADB = SDK / "platform-tools" / exe("adb")


def run(*cmd: object, **kw) -> None:
    done = subprocess.run([str(c) for c in cmd], **kw)
    if done.returncode:
        sys.exit(f"chyba: {Path(str(cmd[0])).name} skončil s kódem {done.returncode}")


def java(*args: object) -> None:
    run(JDK / "bin" / exe("java"), *args)


# ---------------------------------------------------------------- nástroje

def fetch(url: str, digest: str, target: Path) -> None:
    kind, want = digest.split(":")
    h, done, shown = hashlib.new(kind), 0, -1
    with urllib.request.urlopen(url, timeout=60) as r, open(target, "wb") as f:
        total = int(r.headers.get("Content-Length") or 0)
        while chunk := r.read(1 << 20):
            f.write(chunk)
            h.update(chunk)
            done += len(chunk)
            if total and done * 20 // total != shown:
                shown = done * 20 // total
                print(f"\r  {shown * 5} %", end="", flush=True)
    print()
    if h.hexdigest() != want:
        target.unlink()
        sys.exit("chyba: stažený soubor nesouhlasí s otiskem, zahodil jsem ho; zkus to znovu")


def unpack(archive: Path, target: Path) -> None:
    """Rozbalí archiv bez jeho jediné vnější složky; hotová složka se objeví až celá."""
    part = target.with_name(target.name + ".part")
    shutil.rmtree(part, ignore_errors=True)
    with zipfile.ZipFile(archive) as z:
        z.extractall(part)
    inner = [p for p in part.iterdir() if p.is_dir()]
    if len(inner) != 1:
        sys.exit(f"chyba: archiv {archive.name} vypadá jinak, než čekám")
    target.parent.mkdir(parents=True, exist_ok=True)
    inner[0].rename(target)
    shutil.rmtree(part)


def setup(emulator: bool) -> None:
    if os.name != "nt":
        sys.exit("chyba: skript zatím stahuje jen nástroje pro Windows")
    items = [i for i in BASE + (EMULATOR if emulator else []) if not (TOOLS / i[4]).is_dir()]
    if not DESKTOP.is_dir():
        sys.exit("Chybí zdroje Golema. Stáhneš je: git submodule update --init")
    npm = not (DESKTOP / "node_modules" / "jsqr").is_dir()
    if items or npm:
        print(f"Stáhnu do {TOOLS}:\n")
        for name, url, _, size, _ in items:
            print(f"  {name}, {size} MB\n    {url}")
        if npm:
            print("  knihovny stránky (npm, přesné verze z package-lock.json Golema), asi 60 MB\n    https://registry.npmjs.org")
        print(f"\nCelkem {sum(i[3] for i in items)} MB, po rozbalení asi třikrát tolik.")
        print("Java je pod licencí GPLv2 s výjimkou Classpath. Nástroje Androidu mají licenci Googlu:")
        print(f"  {LICENCE}")
        if input("\nSouhlasíš s licencí a mám to stáhnout? Napiš ano: ").strip().lower() not in ("ano", "yes"):
            sys.exit("Nic jsem nestáhl.")
        TOOLS.mkdir(parents=True, exist_ok=True)
        for name, url, digest, _, where in items:
            print(name)
            archive = TOOLS / "stahuje-se.zip"
            fetch(url, digest, archive)
            unpack(archive, TOOLS / where)
            archive.unlink()
        if npm:
            run(shutil.which("npm") or "npm", "ci", "--ignore-scripts", "--no-audit", "--no-fund", cwd=DESKTOP)
    if emulator:
        make_avd()
        print("Emulátor potřebuje zapnutou součást Windows „Platforma hypervisoru systému Windows“ (práva správce a restart).")
    print("Nástroje jsou připravené.")


def make_avd() -> None:
    folder = AVD / "golem.avd"
    folder.mkdir(parents=True, exist_ok=True)
    (AVD / "golem.ini").write_text(f"path={folder}\ntarget=android-36\n", encoding="utf-8")
    (folder / "config.ini").write_text("\n".join([
        "abi.type=x86_64", "hw.cpu.arch=x86_64", "hw.cpu.ncore=4", "hw.ramSize=3072",
        "image.sysdir.1=system-images/android-36/default/x86_64/", "tag.id=default",
        "hw.lcd.width=1080", "hw.lcd.height=2280", "hw.lcd.density=420", "hw.keyboard=yes",
        "hw.camera.back=virtualscene", "hw.gpu.enabled=yes", "hw.gpu.mode=auto",
        "disk.dataPartition.size=4G", "PlayStore.enabled=no", "fastboot.forceColdBoot=yes",
    ]) + "\n", encoding="utf-8")


def start_emulator() -> None:
    program = SDK / "emulator" / exe("emulator")
    if not program.is_file() or not (AVD / "golem.ini").is_file():
        sys.exit("Emulátor tu není. Stáhneš ho: python scripts/build.py --setup --emulator")
    env = dict(os.environ, ANDROID_SDK_ROOT=str(SDK), ANDROID_HOME=str(SDK), ANDROID_AVD_HOME=str(AVD))
    run(program, "-avd", "golem", "-no-snapshot", "-no-boot-anim", "-no-metrics", env=env)


# ---------------------------------------------------------------- sestavení

def version() -> tuple[str, int]:
    name = (ROOT / "VERSION").read_text(encoding="utf-8").strip()
    major, minor, patch = (int(x) for x in name.split("."))
    return name, major * 10000 + minor * 100 + patch


def signing(debug: bool) -> tuple[Path, Path]:
    """Klíč a soubor s heslem; zkušební klíč je zvlášť, ať se s ním nevydá nic omylem."""
    folder = OUT / "debug-key" if debug else TOOLS / "key"
    store, password = folder / "golem.p12", folder / "heslo.txt"
    if not store.is_file():
        folder.mkdir(parents=True, exist_ok=True)
        password.write_text(secrets.token_urlsafe(32), encoding="ascii")
        run(JDK / "bin" / exe("keytool"), "-genkeypair", "-keystore", store, "-storetype", "PKCS12", "-storepass:file", password,
            "-alias", "golem", "-keyalg", "RSA", "-keysize", "4096", "-validity", "18250", "-dname", "CN=Golem")
        if not debug:
            print(f"Nový podpisový klíč: {folder} (zálohuj celou složku)")
    return store, password


def build(debug: bool) -> Path:
    need = {"Java JDK 17": JDK / "bin" / exe("javac"), "Android SDK Build-Tools 36": BUILD_TOOLS, "Android SDK Platform 36": ANDROID_JAR}
    if missing := [name for name, path in need.items() if not path.exists()]:
        sys.exit(f"Chybí: {', '.join(missing)}. Stáhneš je: python scripts/build.py --setup")
    if not (DESKTOP / "node_modules" / "jsqr").is_dir():
        sys.exit("Chybí zdroje Golema nebo knihovny stránky. Stáhneš je: git submodule update --init, potom python scripts/build.py --setup")
    name, code = version()
    work = OUT / "work"
    shutil.rmtree(work, ignore_errors=True)
    (work / "classes").mkdir(parents=True)
    assets = OUT / "assets"

    run("node", "node_modules/vite/bin/vite.js", "build", "--config", "vite.mobile.config.ts", "--outDir", assets / "www",
        "--emptyOutDir", "--logLevel", "error", cwd=DESKTOP, env=dict(os.environ, GOLEM_APP_VERSION=name))
    sys.path.insert(0, str(GOLEM / "scripts"))
    import third_party_licenses  # seznam knihoven a jejich licencí umí Golem

    head = "Knihovny v aplikaci Golem pro Android / Libraries in the Golem app for Android\n\n"
    (assets / "www" / "licence.txt").write_text(third_party_licenses.render(head, third_party_licenses.npm()), encoding="utf-8")

    aapt = BUILD_TOOLS / exe("aapt2")
    run(aapt, "compile", "--dir", ROOT / "res", "-o", work / "res.zip")
    flags = ["--debug-mode"] if debug else []
    run(aapt, "link", work / "res.zip", "-I", ANDROID_JAR, "--manifest", ROOT / "AndroidManifest.xml", "-A", assets, "--java", work / "gen",
        "--min-sdk-version", MIN_SDK, "--target-sdk-version", TARGET_SDK, "--version-code", code, "--version-name", name,
        "-o", work / "base.apk", *flags)

    sources = [*(ROOT / "java").rglob("*.java"), *(work / "gen").rglob("*.java")]
    run(JDK / "bin" / exe("javac"), "--release", "17", "-encoding", "UTF-8", "-Xlint:unchecked",
        "-classpath", ANDROID_JAR, "-d", work / "classes", *sources)
    java("-cp", BUILD_TOOLS / "lib" / "d8.jar", "com.android.tools.r8.D8", "--debug" if debug else "--release", "--min-api", MIN_SDK,
         "--lib", ANDROID_JAR, "--output", work, *(work / "classes").rglob("*.class"))
    # zapsat znovu celý archiv: doplněním do hotového by se rozešly hlavičky souborů
    with zipfile.ZipFile(work / "base.apk") as base, zipfile.ZipFile(work / "full.apk", "w") as full:
        for i in base.infolist():
            full.writestr(zipfile.ZipInfo(i.filename), base.read(i), i.compress_type)
        full.writestr(zipfile.ZipInfo("classes.dex"), (work / "classes.dex").read_bytes(), zipfile.ZIP_DEFLATED)

    run(BUILD_TOOLS / exe("zipalign"), "-f", "-P", "16", "4", work / "full.apk", work / "aligned.apk")
    store, password = signing(debug)
    apk = OUT / f"Golem-Android-{name}{'-debug' if debug else ''}.apk"
    signer = BUILD_TOOLS / "lib" / "apksigner.jar"
    java("-jar", signer, "sign", "--ks", store, "--ks-pass", f"file:{password}", "--min-sdk-version", MIN_SDK, "--v4-signing-enabled", "false",
         "--out", apk, work / "aligned.apk")
    java("-jar", signer, "verify", "--min-sdk-version", MIN_SDK, apk)
    print(f"{apk.relative_to(ROOT)}: {apk.stat().st_size / 1e6:.1f} MB")
    print(f"SHA-256 {hashlib.sha256(apk.read_bytes()).hexdigest()}")
    return apk


def main() -> None:
    for stream in (sys.stdout, sys.stderr):
        stream.reconfigure(encoding="utf-8", errors="replace")
    p = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    p.add_argument("--setup", action="store_true", help="stáhnout nástroje")
    p.add_argument("--emulator", action="store_true", help="emulátor: se --setup stáhnout, jinak spustit")
    p.add_argument("--debug", action="store_true", help="zkušební APK")
    p.add_argument("--install", action="store_true", help="nainstalovat do připojeného telefonu nebo emulátoru")
    a = p.parse_args()
    if a.setup:
        setup(a.emulator)
    elif a.emulator:
        start_emulator()
    else:
        apk = build(a.debug)
        if a.install:
            run(ADB, "install", "-r", apk)


if __name__ == "__main__":
    main()
