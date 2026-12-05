import json
import os
import time

from agents.agent_router import route_user_message
from agents.local_tools import eval_safe_arithmetic
from prompts.prompt_composer import compose_prompt

CONTRACT_VERSION = "1.0"
_BASE_DIR = os.path.dirname(os.path.abspath(__file__))


def _response(
    request_id: str,
    ok: bool,
    result: dict = None,
    error_code: str = None,
    error_detail: str = None,
    duration_ms: int = 0,
) -> str:
    return json.dumps(
        {
            "contract_version": CONTRACT_VERSION,
            "request_id": request_id,
            "ok": ok,
            "error_code": error_code,
            "error_detail": error_detail,
            "result": result or {},
            "metrics": {"duration_ms": duration_ms},
        },
        ensure_ascii=False,
    )


def run_tests() -> dict:
    checks = []

    # Test 1: Prompt compact conserva perfil obligatorio y presupuesto <= 1500
    compact = compose_prompt(
        {
            "budget_mode": "COMPACT_LOCAL",
            "user_name": "Dani",
            "language": "es",
            "time_label": "04/12/2026 03:15 (madrugada)",
            "snapshot": {"connection_mode_label": "LOCAL", "active_engine": "Gemma", "total_exchanges": 5},
            "active_rules": [{"condition_type": "NAME_GUARD", "action_directive": "Usar Dani."}],
        },
        _BASE_DIR,
    )
    ok_compact = "[PERFIL OBLIGATORIO]" in compact["system_prompt"] and "Dani" in compact["system_prompt"] and len(compact["system_prompt"]) <= 1500
    checks.append(("prompt_compact_invariant", ok_compact))

    # Test 2: Prompt full incluye directrices y nombre
    full = compose_prompt(
        {
            "budget_mode": "FULL_ONLINE",
            "user_name": "Dani",
            "language": "es",
            "time_label": "04/12/2026 12:00 (tarde)",
            "snapshot": {"connection_mode_label": "ONLINE", "active_engine": "Gemini", "total_exchanges": 10},
        },
        _BASE_DIR,
    )
    ok_full = "Dani" in full["system_prompt"] and "[DIRECTRICES DE VERACIDAD Y TONO]" in full["system_prompt"]
    checks.append(("prompt_full_invariant", ok_full))

    # Test 3: Herramienta aritmetica AST
    calc = eval_safe_arithmetic("12 * (3 + 4)")
    checks.append(("arithmetic_ast_eval", calc.get("ok") is True and calc.get("formatted") == "84"))

    # Test 4: Router atiende calculo local y delega pregunta libre
    routed_calc = route_user_message({"user_message": "calcula 15 + 27", "user_name": "Dani"})
    routed_free = route_user_message({"user_message": "Explicame la gravedad regular", "user_name": "Dani"})
    checks.append(("agent_router_split", routed_calc.get("handled_locally") is True and routed_free.get("handled_locally") is False))

    # Test 5: Rechazo de expresion no aritmetica en AST
    bad_calc = eval_safe_arithmetic("__import__('os').system('ls')")
    checks.append(("arithmetic_rejects_code", bad_calc.get("ok") is False))

    passed = sum(1 for _, ok in checks if ok)
    return {
        "self_test_passed": passed,
        "self_test_total": len(checks),
        "details": [{"name": name, "passed": ok} for name, ok in checks],
        "all_passed": passed == len(checks),
    }


def health_check() -> dict:
    tpl_path = os.path.join(_BASE_DIR, "prompts", "templates.json")
    manifest_path = os.path.join(_BASE_DIR, "manifest.json")
    templates_ok = os.path.isfile(tpl_path)
    manifest_ok = os.path.isfile(manifest_path)
    tests = run_tests()
    healthy = templates_ok and manifest_ok and tests["all_passed"]
    return {
        "healthy": healthy,
        "templates_present": templates_ok,
        "manifest_present": manifest_ok,
        "self_test_passed": tests["self_test_passed"],
        "self_test_total": tests["self_test_total"],
    }


def dispatch(request_json: str) -> str:
    start = time.monotonic()
    request_id = "unknown"
    try:
        req = json.loads(request_json)
        if not isinstance(req, dict):
            return _response(request_id, False, error_code="INVALID_JSON", error_detail="La peticion debe ser un objeto JSON.")
    except Exception as exc:
        return _response(request_id, False, error_code="INVALID_JSON", error_detail=str(exc))

    request_id = str(req.get("request_id", "unknown"))
    version = str(req.get("contract_version", ""))
    if version != CONTRACT_VERSION:
        return _response(
            request_id,
            False,
            error_code="CONTRACT_MISMATCH",
            error_detail=f"Version esperada '{CONTRACT_VERSION}', recibida '{version}'.",
        )

    module = str(req.get("module", "")).strip()
    action = str(req.get("action", "")).strip()
    payload = req.get("payload")
    if not isinstance(payload, dict):
        payload = {}

    try:
        if module == "prompts" and action == "compose_prompt":
            res = compose_prompt(payload, _BASE_DIR)
        elif module == "agents" and action == "route_tool":
            res = route_user_message(payload)
        elif module == "agents" and action == "eval_math":
            res = eval_safe_arithmetic(str(payload.get("expression", "")))
        elif module == "health" and action == "run_tests":
            res = run_tests()
        elif module == "health" and action == "health_check":
            res = health_check()
        else:
            elapsed = int((time.monotonic() - start) * 1000)
            return _response(
                request_id,
                False,
                error_code="UNKNOWN_ACTION",
                error_detail=f"Modulo/accion no soportado: {module}.{action}",
                duration_ms=elapsed,
            )
        elapsed = int((time.monotonic() - start) * 1000)
        return _response(request_id, True, result=res, duration_ms=elapsed)
    except Exception as exc:
        elapsed = int((time.monotonic() - start) * 1000)
        return _response(
            request_id,
            False,
            error_code="RUNTIME_EXCEPTION",
            error_detail=str(exc),
            duration_ms=elapsed,
        )
