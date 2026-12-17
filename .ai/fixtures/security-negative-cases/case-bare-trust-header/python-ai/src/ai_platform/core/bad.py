# 故意违规反例 SV-003：裸 Header 作为授权依据（AI-RULE-SEC-004）


def resolve_role(request):
    return request.headers.get("X-Role")