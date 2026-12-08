"""Build the desktop MSI and publish it as a GitHub release of o12r/HermesDesktop.

    python scripts/release.py --notes "What changed"

The version comes from ../HermesAndroid/version.properties (run HermesAndroid/scripts/release.py first so both
apps share it). Asset: Hermes-<name>-<code>.msi plus <asset>.sha256 (the in-app updater reads the code from the
asset name and checks the hash).
"""
import argparse, hashlib, os, shutil, subprocess, sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
REPO = "o12r/HermesDesktop"


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--notes", default="")
    ap.add_argument("--offline", action="store_true")
    a = ap.parse_args()
    props = dict(l.split("=", 1) for l in (ROOT.parent / "HermesAndroid" / "version.properties").read_text().split() if "=" in l)
    code, name = props["VERSION_CODE"], props["VERSION_NAME"]
    gradlew = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    cmd = [gradlew, "--no-daemon", ":desktop:packageMsi", "--console=plain"] + (["--offline"] if a.offline else [])
    if subprocess.run(cmd, cwd=ROOT, timeout=1500).returncode:
        sys.exit("build failed")
    msis = list((ROOT / "desktop" / "build" / "compose" / "binaries" / "main" / "msi").glob("*.msi"))
    if not msis:
        sys.exit("no MSI built")
    msis = [max(msis, key=lambda p: p.stat().st_mtime)]
    asset = ROOT / "desktop" / "build" / f"Hermes-{name}-{code}.msi"
    shutil.copy2(msis[0], asset)
    sha = asset.with_name(asset.name + ".sha256")
    sha.write_text(hashlib.sha256(asset.read_bytes()).hexdigest() + "\n")
    subprocess.run(["gh", "release", "create", f"v{name}", str(asset), str(sha), "-R", REPO, "--title", f"v{name}",
                    "--notes", a.notes or f"Version {name} ({code})"], cwd=ROOT, check=True, timeout=900)
    print("published", REPO, f"v{name}")


if __name__ == "__main__":
    main()
