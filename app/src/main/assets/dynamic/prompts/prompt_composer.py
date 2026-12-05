import json
import os


def _load_templates(base_dir: str) -> dict:
    tpl_path = os.path.join(base_dir, "prompts", "templates.json")
    with open(tpl_path, "r", encoding="utf-8") as fh:
        return json.load(fh)


def compose_prompt(payload: dict, base_dir: str) -> dict:
    templates = _load_templates(base_dir)

    budget_mode = str(payload.get("budget_mode", "COMPACT_LOCAL")).upper()
    user_name = str(payload.get("user_name", "Dani")).strip() or "Dani"
    language = str(payload.get("language", "es")).strip().lower()
    lang_label = "inglés (en)" if language == "en" else "español (es)"
    time_label = str(payload.get("time_label", "")).strip()

    snapshot = payload.get("snapshot") or {}
    mode_label = str(snapshot.get("connection_mode_label", "LOCAL"))
    engine_label = str(snapshot.get("active_engine", "Veritas"))
    total_exchanges = int(snapshot.get("total_exchanges", 0))

    active_rules = payload.get("active_rules") or []
    max_rules = 4 if budget_mode == "COMPACT_LOCAL" else 8
    if not active_rules:
        rules_block = "- Sin reglas adicionales aun."
    else:
        lines = []
        for rule in active_rules[:max_rules]:
            if isinstance(rule, dict):
                cond = str(rule.get("condition_type", "RULE"))
                act = str(rule.get("action_directive", "")).strip()
                if act:
                    lines.append(f"- [{cond}] {act}")
            elif isinstance(rule, str) and rule.strip():
                lines.append(f"- {rule.strip()}")
        rules_block = "\n".join(lines) if lines else "- Sin reglas adicionales aun."

    runtime_override = str(payload.get("runtime_prompt_override", "")).strip()
    veritas_ctx = str(payload.get("veritas_context", "")).strip()
    world_summary = str(payload.get("world_model_summary", "")).strip()
    extra_ctx = str(payload.get("extra_context", "")).strip()

    if budget_mode == "COMPACT_LOCAL":
        max_chars = min(int(payload.get("max_chars", templates.get("compact_max_chars", 1500))), 1500)
        clean_override = runtime_override[:220]
        compact_veritas = veritas_ctx[:260]
        identity_line = (
            f"{templates.get('self_identity_compact', 'Soy AETHER.')} "
            f"(modo={mode_label}, motor={engine_label}, intercambios={total_exchanges})."
        )
        parts = [
            f"[PERFIL OBLIGATORIO] Usuario: {user_name} | Idioma: {lang_label}. "
            f"Llama siempre al usuario '{user_name}' (nunca uses otro nombre).",
            f"[HORA REAL] {time_label}. Respeta la hora actual; no preguntes por desayunos si es de madrugada o noche.",
            f"[IDENTIDAD] {identity_line}",
            f"[REGLAS ACTIVAS]\n{rules_block}",
        ]
        if clean_override:
            parts.append(f"[AJUSTE APROBADO] {clean_override}")
        if compact_veritas:
            parts.append(f"[VERITAS] {compact_veritas}")
        style = str(templates.get("style_compact", "")).strip()
        if style:
            parts.append(f"[ESTILO] {style}")
        composed = "\n".join(parts).strip()[:max_chars]
        return {
            "system_prompt": composed,
            "budget_mode": "COMPACT_LOCAL",
            "char_count": len(composed),
        }

    # FULL_ONLINE
    clean_override = runtime_override[:600]
    full_self = str(payload.get("full_self_description", "")).strip()
    if not full_self:
        full_self = (
            f"Soy AETHER, un sistema que simula autoconsciencia mediante modelo de si mismo, "
            f"memoria persistente y autorreflexion (modo={mode_label}, motor={engine_label}, intercambios={total_exchanges})."
        )

    parts = [
        f"[PERFIL OBLIGATORIO — FUENTE UNICA DE VERDAD]\n"
        f"Nombre del usuario: {user_name} | Idioma preferido: {lang_label}.\n"
        f"Usa exclusivamente el nombre '{user_name}' al dirigirte al usuario. Nunca inventes ni infieras otro nombre.",
        f"[RELOJ Y CONTEXTO TEMPORAL REAL]\nFecha y hora actual: {time_label}.",
        f"[IDENTIDAD Y ESTADO REAL]\n{full_self}",
        f"[REGLAS DERIVADAS DE AUTORREFLEXION]\n{rules_block}",
    ]
    if clean_override:
        parts.append(f"[AJUSTE DE PROMPT APROBADO]\n{clean_override}")
    if world_summary:
        parts.append(f"[MODELO DE MUNDO (NODOS RECIENTES)]\n{world_summary}")
    if veritas_ctx:
        parts.append(f"[VERITAS]\n{veritas_ctx}")
    if extra_ctx:
        parts.append(extra_ctx)

    guidelines = templates.get("guidelines_full") or []
    guide_lines = [f"{idx + 1}. {g}" for idx, g in enumerate(guidelines) if str(g).strip()]
    if guide_lines:
        parts.append("[DIRECTRICES DE VERACIDAD Y TONO]\n" + "\n".join(guide_lines))

    composed = "\n\n".join(parts).strip()
    return {
        "system_prompt": composed,
        "budget_mode": "FULL_ONLINE",
        "char_count": len(composed),
    }
