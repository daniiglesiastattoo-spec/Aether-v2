import re
from agents.local_tools import eval_safe_arithmetic, format_status_summary


_MATH_PATTERN = re.compile(
    r"(?i)^(?:calcula|cuanto\s+es|cuánto\s+es|resuelve|opera)?\s*([0-9().\s]*(?:[+\-*/%][0-9().\s]*)+)\s*\??$"
)


def route_user_message(payload: dict) -> dict:
    user_message = str(payload.get("user_message", "")).strip()
    user_name = str(payload.get("user_name", "Dani")).strip() or "Dani"
    time_label = str(payload.get("time_label", "")).strip()
    snapshot = payload.get("snapshot") or {}

    if not user_message:
        return {
            "handled_locally": False,
            "proposed_tool": None,
            "tool_args": {},
            "reply_text": None,
        }

    # 1. Cálculo aritmético puro determinista (incluye paréntesis)
    math_match = _MATH_PATTERN.match(user_message)
    if math_match:
        expr = math_match.group(1).strip()
        if any(ch.isdigit() for ch in expr) and any(op in expr for op in "+-*/%"):
            calc = eval_safe_arithmetic(expr)
            if calc.get("ok"):
                return {
                    "handled_locally": True,
                    "proposed_tool": "arithmetic_eval",
                    "tool_args": {"expression": calc["expression"]},
                    "reply_text": f"{user_name}, el resultado de {calc['expression']} es {calc['formatted']}.",
                }

    lower = user_message.lower()

    # 2. Consulta determinista de hora real
    if re.search(r"(?i)\b(qu[eé]\s+hora\s+es|dime\s+la\s+hora|fecha\s+y\s+hora)\b", lower) and time_label:
        return {
            "handled_locally": True,
            "proposed_tool": "clock_read",
            "tool_args": {"time_label": time_label},
            "reply_text": f"{user_name}, ahora mismo es {time_label}.",
        }

    # 3. Consulta determinista de estado técnico
    if re.search(r"(?i)\b(estado\s+t[eé]cnico|diagnostico\s+r[aá]pido|diagn[oó]stico\s+r[aá]pido)\b", lower):
        return {
            "handled_locally": True,
            "proposed_tool": "status_summary",
            "tool_args": {},
            "reply_text": format_status_summary(snapshot),
        }

    # 4. Por defecto delega al flujo LLM/Veritas en Kotlin
    return {
        "handled_locally": False,
        "proposed_tool": None,
        "tool_args": {},
        "reply_text": None,
    }
