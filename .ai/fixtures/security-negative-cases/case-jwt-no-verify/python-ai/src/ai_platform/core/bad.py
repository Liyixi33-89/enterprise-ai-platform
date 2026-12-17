# 故意违规反例 SV-004：JWT 解码未验签（AI-RULE-SEC-005）


def decode_unsafe(token):
    return jwt.decode(token, options={"verify_signature": False})