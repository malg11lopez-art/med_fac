#!/usr/bin/env python3
"""Apply verified NeoForge 1.21.1 / GeckoLib compile fixes to the v0.9 source tree."""
from pathlib import Path
import base64
import gzip
import subprocess
import shutil
import sys

if len(sys.argv) != 2:
    raise SystemExit("usage: apply_build_patches.py PROJECT_DIR")
project = Path(sys.argv[1]).resolve()
root = project / "src/main/java/com/medievalfactions"

# Pin the mod metadata version to the actual v0.9.1-alpha source being built.
properties_file = project / "gradle.properties"
if not properties_file.is_file():
    raise SystemExit("gradle.properties is missing")
property_lines = properties_file.read_text(encoding="utf-8").splitlines()
version_indices = [i for i, line in enumerate(property_lines) if line.strip().startswith("mod_version=")]
if len(version_indices) != 1:
    raise SystemExit(f"Expected one mod_version property, found {len(version_indices)}")
if property_lines[version_indices[0]].strip() != "mod_version=0.9.1-alpha":
    property_lines[version_indices[0]] = "mod_version=0.9.1-alpha"
    properties_file.write_text("\n".join(property_lines) + "\n", encoding="utf-8")
print("Pinned MEDIEVAL FACTIONS version to 0.9.1-alpha")

# Apply the reviewed source/resource enhancement patch before compatibility checks.
# The payload is split into text chunks because the GitHub contents API is text-oriented.
patch_dir = Path(__file__).resolve().parent / "feature_patch"
patch_parts = sorted(patch_dir.glob("part*.b64")) if patch_dir.exists() else []
already_enhanced = (
    (root / "item/MFPotionItem.java").exists()
    and (project / "src/main/resources/assets/medieval_factions/animations/entities/guard_full.animation.json").exists()
    and (root / "gametest/MFRegistryGameTests.java").exists()
)
if already_enhanced:
    print("Source archive already contains v0.9.1 gameplay/resource enhancements; skipping binary patch.")
elif patch_parts:
    payload = "".join(part.read_text(encoding="ascii").strip() for part in patch_parts)
    try:
        patch_bytes = gzip.decompress(base64.b64decode(payload, validate=True))
    except Exception as exc:
        raise SystemExit(f"Could not decode enhancement patch: {exc}")
    result = subprocess.run(
        ["patch", "--batch", "--forward", "-p1"],
        cwd=project,
        input=patch_bytes,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    print(result.stdout.decode("utf-8", errors="replace"))
    if result.returncode != 0:
        raise SystemExit(f"Enhancement patch failed with exit code {result.returncode}")
    print(f"Applied source/resource enhancements ({len(patch_parts)} patch chunks).")
else:
    raise SystemExit("Source lacks v0.9.1 enhancements and no feature patch bundle is available.")


# Apply the audited player-skin/audio-quality patch after the gameplay enhancement patch.
# The marker is deliberately written by the patch into the validator so a partially
# applied tree cannot be mistaken for a complete quality upgrade.
quality_patch_dir = Path(__file__).resolve().parent / "quality_patch"
quality_patch_parts = sorted(quality_patch_dir.glob("part*.b64")) if quality_patch_dir.exists() else []
quality_validator = project / "tools/validate_assets.py"
quality_skin_layer = root / "client/MFPlayerSkinLayer.java"
quality_marker_present = (
    quality_skin_layer.exists()
    and quality_validator.exists()
    and "FULL_AUDIO_META_VALIDATION_V1" in quality_validator.read_text(encoding="utf-8")
)
if quality_marker_present:
    print("Player skin renderer and strict audio/resource checks already present; skipping quality patch.")
elif quality_patch_parts:
    quality_payload = "".join(part.read_text(encoding="ascii").strip() for part in quality_patch_parts)
    try:
        quality_patch_bytes = gzip.decompress(base64.b64decode(quality_payload, validate=True))
    except Exception as exc:
        raise SystemExit(f"Could not decode quality patch: {exc}")
    quality_result = subprocess.run(
        ["patch", "--batch", "--forward", "-p1"],
        cwd=project,
        input=quality_patch_bytes,
        stdout=subprocess.PIPE,
        stderr=subprocess.STDOUT,
    )
    print(quality_result.stdout.decode("utf-8", errors="replace"))
    if quality_result.returncode != 0:
        raise SystemExit(f"Resource/skin quality patch failed with exit code {quality_result.returncode}")
    print(f"Applied player-skin/audio-quality patch ({len(quality_patch_parts)} chunks).")
else:
    raise SystemExit("Player-skin/audio-quality patch bundle is missing.")



# Overlay the audited server networking implementation into the canonical ZIP build.
# The phase2 snapshot is a source overlay, not just a QA export: this keeps the
# network payload declarations that were added after the original v0.9.0 archive.
server_network_overlay = (
    Path(__file__).resolve().parent
    / "phase2_src/src/main/java/com/medievalfactions/network/MFPlayerSkinServerNetwork.java"
)
server_network_target = root / "network/MFPlayerSkinServerNetwork.java"
if not server_network_overlay.is_file():
    raise SystemExit("Missing server networking source overlay")
server_network_target.parent.mkdir(parents=True, exist_ok=True)
server_network_target.write_text(server_network_overlay.read_text(encoding="utf-8"), encoding="utf-8")
print("Applied serverbound and clientbound payload registration overlay")

# Overlay deterministic racial genetics extension into the canonical ZIP build.
race_overlay = Path(__file__).resolve().parent / "phase2_src/src/main/java/com/medievalfactions/domain/MFRaceGeneticsExtension.java"
race_target = root / "domain/MFRaceGeneticsExtension.java"
if not race_overlay.is_file():
    raise SystemExit("Missing racial genetics source overlay")
race_target.write_text(race_overlay.read_text(encoding="utf-8"), encoding="utf-8")
print("Applied deterministic racial genetics extension")

race_test_overlay = Path(__file__).resolve().parent / "phase2_src/tools/MFRaceGeneticsSelfTest.java"
race_test_target = project / "tools/MFRaceGeneticsSelfTest.java"
race_test_target.parent.mkdir(parents=True, exist_ok=True)
if not race_test_overlay.is_file():
    raise SystemExit("Missing racial genetics self-test overlay")
race_test_target.write_text(race_test_overlay.read_text(encoding="utf-8"), encoding="utf-8")
domain_test_script = project / "tools/run_domain_tests.sh"
domain_test_text = domain_test_script.read_text(encoding="utf-8")
if "MFRaceGeneticsExtension.java" not in domain_test_text:
    source_lines = domain_test_text.splitlines()
    source_index = next((i for i, line in enumerate(source_lines)
                         if "MFServerRuntimeScheduler.java" in line), -1)
    if source_index < 0:
        raise SystemExit("Could not locate domain test source list for racial genetics")
    source_lines[source_index + 1:source_index + 1] = [
        '  "$ROOT/src/main/java/com/medievalfactions/domain/MFRaceGeneticsExtension.java" \\',
        '  "$ROOT/tools/MFRaceGeneticsSelfTest.java" \\',
    ]
    domain_test_text = "\n".join(source_lines) + "\n"
    if "MFPlayerSkinRulesSelfTest" not in domain_test_text:
        raise SystemExit("Could not locate final domain self-test invocation")
    domain_test_text += '\njava -ea -cp "$OUT" com.medievalfactions.tools.MFRaceGeneticsSelfTest\n'
    domain_test_script.write_text(domain_test_text, encoding="utf-8")

