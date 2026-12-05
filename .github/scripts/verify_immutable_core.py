#!/usr/bin/env python3
"""Verificador CI del manifiesto SHA-256 del núcleo inmutable de AETHER.

Reglas:
1. Comprueba que cada archivo listado en .github/immutable_core_manifest.sha256
   exista y coincida con su SHA-256 sellado.
2. Si se indica --base-ref (modo pull_request), revisa `git diff --name-only`
   y falla si el PR toca cualquier archivo del núcleo inmutable, .github/,
   CODEOWNERS o keystores, SALVO que --core-approved sea 'true'
   (etiqueta humana 'core-change-approved').
"""

import argparse
import hashlib
import os
import subprocess
import sys
from pathlib import Path


SENSITIVE_EXTRA_PREFIXES = (
    ".github/",
    "gradle/",
)

SENSITIVE_EXACT_NAMES = {
    "CODEOWNERS",
    "build.gradle.kts",
    "settings.gradle.kts",
    "debug.keystore",
    "my-upload-key.jks",
}


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(65536), b""):
            h.update(chunk)
    return h.hexdigest()


def load_manifest(manifest_path: Path) -> dict[str, str]:
    entries: dict[str, str] = {}
    if not manifest_path.exists():
        raise FileNotFoundError(f"Manifiesto no encontrado: {manifest_path}")
    for line_no, raw in enumerate(manifest_path.read_text(encoding="utf-8").splitlines(), start=1):
        line = raw.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split(None, 1)
        if len(parts) != 2 or len(parts[0]) != 64:
            raise ValueError(f"Formato inválido en línea {line_no} de {manifest_path}: {raw!r}")
        digest, rel_path = parts[0].lower(), parts[1].strip().lstrip("./")
        entries[rel_path] = digest
    if not entries:
        raise ValueError("El manifiesto del núcleo inmutable está vacío.")
    return entries


def get_git_changed_files(repo_root: Path, base_ref: str) -> list[str]:
    cmd = ["git", "-C", str(repo_root), "diff", "--name-only", f"{base_ref}...HEAD"]
    res = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if res.returncode != 0:
        raise RuntimeError(f"git diff falló ({res.returncode}): {res.stderr.strip()}")
    return [line.strip() for line in res.stdout.splitlines() if line.strip()]


def main() -> int:
    parser = argparse.ArgumentParser(description="Verifica integridad del núcleo inmutable en AETHER")
    parser.add_argument("--repo-root", default=".", help="Raíz del repositorio")
    parser.add_argument("--manifest", default=".github/immutable_core_manifest.sha256", help="Ruta al manifiesto SHA-256")
    parser.add_argument("--base-ref", default="", help="Referencia base git para PR (ej. origin/main)")
    parser.add_argument("--core-approved", default="false", help="'true' si existe autorización explícita humana")
    args = parser.parse_args()

    repo_root = Path(args.repo_root).resolve()
    manifest_path = (repo_root / args.manifest).resolve() if not os.path.isabs(args.manifest) else Path(args.manifest)
    core_approved = args.core_approved.strip().lower() == "true"

    try:
        entries = load_manifest(manifest_path)
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 2

    mismatches: list[str] = []
    for rel_path, expected_sha in entries.items():
        target = repo_root / rel_path
        if not target.exists():
            mismatches.append(f"{rel_path}: archivo ausente")
            continue
        actual_sha = sha256_file(target)
        if actual_sha != expected_sha:
            mismatches.append(f"{rel_path}: SHA-256 modificado (esperado {expected_sha[:12]}..., actual {actual_sha[:12]}...)")

    pr_touched_core: list[str] = []
    if args.base_ref:
        try:
            changed_files = get_git_changed_files(repo_root, args.base_ref)
        except Exception as exc:
            print(f"ERROR obteniendo diff contra {args.base_ref}: {exc}", file=sys.stderr)
            return 2

        core_set = set(entries.keys())
        for changed in changed_files:
            norm = changed.replace("\\", "/").lstrip("./")
            is_core = norm in core_set
            is_sensitive = norm in SENSITIVE_EXACT_NAMES or any(norm.startswith(p) for p in SENSITIVE_EXTRA_PREFIXES)
            if is_core or is_sensitive:
                pr_touched_core.append(norm)

    if not mismatches and not pr_touched_core:
        print(f"OK: {len(entries)} archivos del núcleo inmutable coinciden exactamente con el manifiesto.")
        return 0

    if core_approved:
        print("AUTORIZADO: se detectaron cambios en núcleo inmutable con etiqueta humana 'core-change-approved'.")
        if mismatches:
            print("Archivos cuyo hash difiere del manifiesto actual (recuerda regenerar .github/immutable_core_manifest.sha256 tras aprobar):")
            for m in mismatches:
                print(f"  - {m}")
        if pr_touched_core:
            print("Archivos protegidos tocados en este PR:")
            for p in pr_touched_core:
                print(f"  - {p}")
        return 0

    print("BLOQUEO CI: Se modificó el núcleo inmutable o configuración crítica sin etiqueta de autorización 'core-change-approved'.", file=sys.stderr)
    for m in mismatches:
        print(f"  [HASH] {m}", file=sys.stderr)
    for p in pr_touched_core:
        print(f"  [DIFF] {p}", file=sys.stderr)
    return 1


if __name__ == "__main__":
    sys.exit(main())
