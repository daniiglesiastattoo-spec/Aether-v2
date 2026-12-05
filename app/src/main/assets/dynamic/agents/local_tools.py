import ast
import operator
import re

_BIN_OPS = {
    ast.Add: operator.add,
    ast.Sub: operator.sub,
    ast.Mult: operator.mul,
    ast.Div: operator.truediv,
    ast.FloorDiv: operator.floordiv,
    ast.Mod: operator.mod,
    ast.Pow: operator.pow,
}

_UNARY_OPS = {
    ast.UAdd: operator.pos,
    ast.USub: operator.neg,
}

_ALLOWED_EXPR_RE = re.compile(r"^[0-9+\-*/().%\s]+$")


def _eval_node(node: ast.AST, depth: int = 0) -> float:
    if depth > 16:
        raise ValueError("Expresion demasiado profunda")
    if isinstance(node, ast.Expression):
        return _eval_node(node.body, depth + 1)
    if isinstance(node, ast.Constant) and isinstance(node.value, (int, float)) and not isinstance(node.value, bool):
        return float(node.value)
    if isinstance(node, ast.BinOp) and type(node.op) in _BIN_OPS:
        left = _eval_node(node.left, depth + 1)
        right = _eval_node(node.right, depth + 1)
        if isinstance(node.op, ast.Pow) and abs(right) > 12:
            raise ValueError("Exponente fuera de rango permitido")
        if isinstance(node.op, (ast.Div, ast.FloorDiv, ast.Mod)) and right == 0:
            raise ZeroDivisionError("Division por cero")
        return float(_BIN_OPS[type(node.op)](left, right))
    if isinstance(node.op if hasattr(node, "op") else None, tuple(_UNARY_OPS.keys())) and isinstance(node, ast.UnaryOp):
        return float(_UNARY_OPS[type(node.op)](_eval_node(node.operand, depth + 1)))
    raise ValueError(f"Operacion aritmetica no permitida: {type(node).__name__}")


def eval_safe_arithmetic(expression: str) -> dict:
    clean = (expression or "").strip()
    if not clean or len(clean) > 64 or not _ALLOWED_EXPR_RE.fullmatch(clean):
        return {"ok": False, "error": "Expresion vacia, demasiado larga o con caracteres no permitidos"}
    try:
        tree = ast.parse(clean, mode="eval")
        val = _eval_node(tree)
        if val.is_integer():
            formatted = str(int(val))
        else:
            formatted = f"{val:.4f}".rstrip("0").rstrip(".")
        return {"ok": True, "expression": clean, "value": val, "formatted": formatted}
    except Exception as exc:
        return {"ok": False, "error": str(exc)}


def format_status_summary(snapshot: dict) -> str:
    mode = str(snapshot.get("connection_mode_label", "LOCAL"))
    engine = str(snapshot.get("active_engine", "Veritas"))
    exchanges = int(snapshot.get("total_exchanges", 0))
    nodes = int(snapshot.get("total_world_nodes", 0))
    return (
        f"Estado operativo: modo={mode}, motor={engine}, "
        f"intercambios={exchanges}, nodos_grafo={nodes}."
    )
