from __future__ import annotations

import re
from typing import Any


def _parse_amount(text: str) -> float | None:
    m = re.search(r"[₹$€£]?\s*(\d+(?:,\d{3})*(?:\.\d{1,2})?)", text.strip())
    if not m:
        return None
    try:
        return float(m.group(1).replace(",", ""))
    except ValueError:
        return None


def _looks_like_amount_or_phone(text: str) -> bool:
    t = text.strip()
    if not t:
        return True
    if re.fullmatch(r"[₹$€£]?\s*\d+(?:,\d{3})*(?:\.\d{1,2})?", t):
        return True
    if t.startswith("+91") or "••••" in t or re.fullmatch(r"X+\d{3,4}", t, re.I):
        return True
    return False


def _line_x_norm(line: dict[str, Any], img_w: float) -> float:
    if "x_norm" in line and line["x_norm"] is not None:
        return float(line["x_norm"])
    return float(line["x"]) / max(img_w, 1.0)


def parse_phonepe_lines(
    lines: list[dict[str, Any]],
    img_w: float = 1080.0,
    img_h: float = 2400.0,
) -> dict[str, Any]:
    ordered = sorted(lines, key=lambda l: (float(l["y"]), float(l["x"])))
    full_text = "\n".join(str(l.get("text", "")) for l in ordered)

    if re.search(r"\bPaid to\b", full_text, re.I):
        direction, party_anchor = "debit", "Paid to"
    elif re.search(r"\bReceived from\b", full_text, re.I):
        direction, party_anchor = "credit", "Received from"
    else:
        direction, party_anchor = "unknown", None

    party: str | None = None
    party_y: float | None = None
    max_party_dy = 0.12 * img_h
    if party_anchor:
        for i, line in enumerate(ordered):
            if re.fullmatch(party_anchor, str(line.get("text", "")).strip(), re.I):
                anchor_y = float(line["y"])
                candidates = [
                    nxt
                    for nxt in ordered[i + 1 :]
                    if 0.0 <= (float(nxt["y"]) - anchor_y) <= max_party_dy
                    and _line_x_norm(nxt, img_w) < 0.75
                    and not _looks_like_amount_or_phone(str(nxt.get("text", "")))
                ]
                if candidates:
                    candidates.sort(key=lambda c: (float(c["y"]), float(c["x"])))
                    party = str(candidates[0]["text"]).strip()
                    party_y = float(candidates[0]["y"])
                break

    amount: float | None = None
    amount_candidates: list[tuple[float, float, float]] = []
    for line in ordered:
        txt = str(line.get("text", "")).strip()
        if _line_x_norm(line, img_w) > 0.75 and re.fullmatch(
            r"[₹$€£]?\s*\d+(?:,\d{3})*(?:\.\d{1,2})?", txt
        ):
            val = _parse_amount(txt)
            if val is not None:
                y_dist = (
                    abs(float(line["y"]) - party_y)
                    if party_y is not None
                    else float(line["y"])
                )
                conf = float(line.get("conf", 0.0))
                amount_candidates.append((y_dist, -conf, val))

    if amount_candidates:
        amount_candidates.sort()
        amount = amount_candidates[0][2]

    note: str | None = None
    max_note_dy = 0.08 * img_h
    for i, line in enumerate(ordered):
        if re.fullmatch(r"Message", str(line.get("text", "")).strip(), re.I):
            anchor_y = float(line["y"])
            for nxt in ordered[i + 1 :]:
                if (float(nxt["y"]) - anchor_y) > max_note_dy:
                    break
                candidate = str(nxt.get("text", "")).strip()
                if not candidate:
                    continue
                if re.search(
                    r"Transaction ID|Debited from|Credited to|UPI Ref",
                    candidate,
                    re.I,
                ):
                    break
                note = candidate
                break
            break

    banking_name: str | None = None
    max_bank_dy = 0.06 * img_h
    for i, line in enumerate(ordered):
        if re.fullmatch(r"Banking Name", str(line.get("text", "")).strip(), re.I):
            anchor_y = float(line["y"])
            for nxt in ordered[i + 1 :] + [line]:
                if nxt is not line and (float(nxt["y"]) - anchor_y) > max_bank_dy:
                    break
                txt = str(nxt.get("text", "")).strip()
                if ":" in txt:
                    cleaned = re.sub(r"^.*?:\s*", "", txt).strip()
                    if cleaned:
                        banking_name = cleaned
                        break
                elif nxt is not line and txt:
                    banking_name = re.sub(r"^:\s*", "", txt).strip()
                    break
            break

    account: str | None = None
    max_acct_dy = 0.10 * img_h
    for i, line in enumerate(ordered):
        if re.search(
            r"^(Debited from|Credited to)$", str(line.get("text", "")).strip(), re.I
        ):
            anchor_y = float(line["y"])
            for nxt in ordered[i + 1 :]:
                if (float(nxt["y"]) - anchor_y) > max_acct_dy:
                    break
                m = re.search(r"\b(X+\d{3,4})\b", str(nxt.get("text", "")), re.I)
                if m:
                    account = m.group(1).upper()
                    break
            if account:
                break

    utr_match = re.search(r"UPI\s*Ref\s*No\s*[:\-]?\s*(\d{12})", full_text, re.I)
    tx_match = re.search(r"\b(T\d{15,})\b", full_text)
    dt_match = re.search(
        r"(\d{1,2}:\d{2}\s*(?:am|pm)\s+on\s+\d{1,2}\s+[A-Za-z]{3}\s+\d{4})",
        full_text,
        re.I,
    )

    party_invalid = party is None or _looks_like_amount_or_phone(party)
    needs_review = (
        amount is None
        or utr_match is None
        or party_invalid
        or (direction == "debit" and account is None)
    )

    return {
        "app": "phonepe",
        "kind": "transfer",
        "direction": direction,
        "amount": amount,
        "party": party,
        "banking_name": banking_name,
        "counterparty_bank": None,
        "account": account,
        "note": note,
        "datetime": dt_match.group(1) if dt_match else None,
        "phonepe_tx_id": tx_match.group(1) if tx_match else None,
        "gpay_tx_id": None,
        "utr": utr_match.group(1) if utr_match else None,
        "needs_review": needs_review,
    }