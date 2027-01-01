from __future__ import annotations

import re
from typing import Any

from parse_gpay import parse_gpay_lines
from parse_phonepe import parse_phonepe_lines

DATE_MONTH_RE = re.compile(
    r"\b(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec)[a-z]*\b",
    re.IGNORECASE,
)
LOOSE_DT_PHONEPE_RE = re.compile(
    r"(\d{1,2}:\d{2})\s*(am|pm)\s*(?:on)?\s*(\d{1,2})\s*([a-z]{3,9})\s*(\d{4})",
    re.IGNORECASE,
)
LOOSE_DT_GPAY_RE = re.compile(
    r"(\d{1,2})\s*([a-z]{3,9})\s*(\d{4})\s*,?\s*(\d{1,2}:\d{2})\s*(am|pm)",
    re.IGNORECASE,
)
GPAY_ID_RE = re.compile(r"^C[Il]CAg[A-Za-z0-9_-]{7,}$")
UTR_RE = re.compile(r"^\d{12}$")


def compact_text(text: str) -> str:
    return re.sub(r"[^a-z0-9]+", "", text.lower())


def detect_app_from_lines(lines: list[dict[str, Any]]) -> str:
    joined = " ".join(compact_text(str(ln.get("text", ""))) for ln in lines)
    if (
        "phonepetransactionid" in joined
        or "upirefno" in joined
        or "creditedto" in joined
        or "debitedfrom" in joined
        or "receivedfrom" in joined
        or "paidto" in joined
    ):
        return "phonepe"
    if (
        "googlepay" in joined
        or "googletransactionid" in joined
        or "upireferencenumber" in joined
        or "upireference" in joined
    ):
        return "gpay"
    return "unknown"


def extract_phonepe_tx_id(lines: list[dict[str, Any]]) -> str | None:
    for i, ln in enumerate(lines):
        txt = str(ln.get("text", ""))
        c = compact_text(txt)
        m = re.search(r"(T\d{18,})", txt.upper())
        if m:
            return m.group(1)
        if "phonepetransactionid" in c and i + 1 < len(lines):
            nxt = re.sub(r"\s+", "", str(lines[i + 1].get("text", "")).upper())
            m2 = re.search(r"(T\d{15,})", nxt)
            if m2:
                return m2.group(1)
    return None


def fallback_datetime(lines: list[dict[str, Any]]) -> str | None:
    for ln in lines:
        txt = re.sub(r"\s+", " ", str(ln.get("text", "")).strip())
        m = LOOSE_DT_PHONEPE_RE.search(txt)
        if m:
            hhmm, ap, day, mon, yr = m.groups()
            return f"{hhmm} {ap.lower()} on {int(day)} {mon[:3].title()} {yr}"
        m2 = LOOSE_DT_GPAY_RE.search(txt)
        if m2:
            day, mon, yr, hhmm, ap = m2.groups()
            return f"{int(day)} {mon[:3].title()} {yr}, {hhmm} {ap.lower()}"
    return None


def is_date_like_amount(line_text: str, amount_str: str) -> bool:
    low = line_text.lower()
    if not DATE_MONTH_RE.search(low):
        return False
    return bool(
        re.search(
            rf"(?:^|[^0-9.]){re.escape(amount_str)}(?=$|[^0-9.])",
            low,
        )
    )


def normalize_gpay_tx_id(raw: str | None) -> tuple[str | None, bool]:
    if not raw:
        return None, False
    cleaned = re.sub(r"\s+", "", raw.strip())
    suspicious = not GPAY_ID_RE.match(cleaned) or any(ch in cleaned for ch in ("0", "l"))
    return cleaned, suspicious


def compute_dedup_key(parsed: dict[str, Any]) -> str | None:
    app = parsed.get("app") or "unknown"
    utr = parsed.get("utr")
    if utr and UTR_RE.match(str(utr)):
        return f"{app}:utr:{utr}"
    if parsed.get("phonepe_tx_id"):
        return f"{app}:tx:{parsed['phonepe_tx_id']}"
    if parsed.get("gpay_tx_id"):
        return f"{app}:gpay:{parsed['gpay_tx_id']}"
    return None


def apply_receipt_guards(
    parsed: dict[str, Any], raw_lines: list[dict[str, Any]]
) -> dict[str, Any]:
    reasons: list[str] = list(parsed.get("_review_reasons") or [])

    amount = parsed.get("amount")
    if amount is None:
        reasons.append("missing_amount")
    else:
        amt_str = f"{amount:g}" if isinstance(amount, float) else str(amount)
        for ln in raw_lines:
            txt = str(ln.get("text", ""))
            if amt_str in txt and is_date_like_amount(txt, amt_str):
                reasons.append("amount_collides_with_date")
                break

    if parsed.get("app") == "gpay":
        raw_id = parsed.get("gpay_tx_id")
        parsed["raw_gpay_tx_id"] = raw_id
        tx_id, id_suspicious = normalize_gpay_tx_id(raw_id)
        parsed["gpay_tx_id"] = tx_id
        if id_suspicious:
            reasons.append("gpay_tx_id_ambiguous")
        if parsed.get("kind") == "transfer" and not UTR_RE.match(
            str(parsed.get("utr") or "")
        ):
            reasons.append("missing_or_invalid_utr")
        if not parsed.get("account"):
            reasons.append("missing_account")

    if not parsed.get("datetime"):
        reasons.append("missing_datetime")

    reasons = sorted(set(reasons))
    parsed["_review_reasons"] = reasons
    parsed["needs_review"] = bool(parsed.get("needs_review")) or bool(reasons)
    parsed["dedup_key"] = compute_dedup_key(parsed)
    return parsed


def parse_receipt_lines(
    lines: list[dict[str, Any]],
    img_w: float = 1080.0,
    img_h: float = 2400.0,
) -> dict[str, Any]:
    app = detect_app_from_lines(lines)
    if app == "phonepe":
        parsed = parse_phonepe_lines(lines, img_w=img_w, img_h=img_h)
        if not parsed.get("phonepe_tx_id"):
            parsed["phonepe_tx_id"] = extract_phonepe_tx_id(lines)
    elif app == "gpay":
        parsed = parse_gpay_lines(lines, img_w=img_w, img_h=img_h)
    else:
        parsed = {
            "app": "unknown",
            "kind": "transfer",
            "direction": "unknown",
            "amount": None,
            "party": None,
            "banking_name": None,
            "counterparty_bank": None,
            "account": None,
            "note": None,
            "datetime": None,
            "phonepe_tx_id": None,
            "gpay_tx_id": None,
            "utr": None,
            "needs_review": True,
            "_review_reasons": ["unknown_app"],
        }

    if not parsed.get("datetime"):
        parsed["datetime"] = fallback_datetime(lines)

    return apply_receipt_guards(parsed, lines)