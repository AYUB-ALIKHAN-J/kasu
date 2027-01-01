from __future__ import annotations

import re
from typing import Any

MONTH_NAMES = {
    "jan", "feb", "mar", "apr", "may", "jun",
    "jul", "aug", "sep", "oct", "nov", "dec",
}


def _clean_amount(text: str) -> float | None:
    m = re.search(r"[₹$€£]?\s*(\d+(?:,\d{3})*(?:\.\d{1,2})?)", text.strip())
    if not m:
        return None
    try:
        return float(m.group(1).replace(",", ""))
    except ValueError:
        return None


def _line_x_norm(line: dict[str, Any], img_w: float) -> float:
    if "x_norm" in line and line["x_norm"] is not None:
        return float(line["x_norm"])
    return float(line["x"]) / max(img_w, 1.0)


def _line_y_norm(line: dict[str, Any], img_h: float) -> float:
    if "y_norm" in line and line["y_norm"] is not None:
        return float(line["y_norm"])
    return float(line["y"]) / max(img_h, 1.0)


def _below_anchor(
    ordered: list[dict[str, Any]],
    anchor_regex: str,
    img_h: float,
    img_w: float,
    max_dy_ratio: float = 0.05,
    max_x_norm: float = 1.0,
) -> str | None:
    max_dy = max_dy_ratio * img_h
    for i, line in enumerate(ordered):
        txt = str(line.get("text", "")).strip()
        if re.search(anchor_regex, txt, re.I):
            if ":" in txt:
                after = txt.split(":", 1)[1].strip()
                if after:
                    return after
            anchor_y = float(line["y"])
            for nxt in ordered[i + 1 :]:
                if (float(nxt["y"]) - anchor_y) > max_dy:
                    break
                x_norm = _line_x_norm(nxt, img_w)
                cand = str(nxt.get("text", "")).strip()
                if cand and x_norm <= max_x_norm:
                    return cand
            break
    return None


def _extract_account(ordered: list[dict[str, Any]], img_h: float) -> str | None:
    for line in ordered:
        y_norm = _line_y_norm(line, img_h)
        if not (0.45 <= y_norm <= 0.78):
            continue
        txt = str(line.get("text", "")).strip()
        lower = txt.lower()
        if any(
            k in lower
            for k in ("upi", "ref", "transaction id", "okaxis", "okicici", "google pay")
        ):
            continue
        m = re.search(r"\b([A-Za-z][A-Za-z\s]{2,}?)\s+(\d{4})\b", txt)
        if m:
            bank_part = m.group(1).strip()
            first_word = bank_part.split()[0].lower()
            if first_word in MONTH_NAMES:
                continue
            return f"{bank_part} {m.group(2)}"
    return None


def parse_gpay_lines(
    lines: list[dict[str, Any]],
    img_w: float = 1080.0,
    img_h: float = 2400.0,
) -> dict[str, Any]:
    ordered = sorted(lines, key=lambda l: (float(l["y"]), float(l["x"])))
    full_text = "\n".join(str(l.get("text", "")) for l in ordered)

    party: str | None = None
    direction = "unknown"
    kind = "transfer"

    for line in ordered:
        y_norm = _line_y_norm(line, img_h)
        if y_norm > 0.35:
            break
        txt = str(line.get("text", "")).strip()
        m_to = re.match(r"^(?:To|Paid to)\s+(.+)$", txt, re.I)
        m_from = re.match(r"^(?:From|Received from)\s+(.+)$", txt, re.I)
        if m_to and "@" not in m_to.group(1):
            direction = "debit"
            party = m_to.group(1).strip()
            break
        if m_from and "@" not in m_from.group(1):
            direction = "credit"
            party = m_from.group(1).strip()
            if "reward" in party.lower():
                kind = "reward"
            break

    amount: float | None = None
    amount_y: float | None = None
    amount_cands: list[tuple[float, float, float]] = []
    for line in ordered:
        txt = str(line.get("text", "")).strip()
        y_norm = _line_y_norm(line, img_h)
        x_norm = _line_x_norm(line, img_w)
        h = float(line.get("h", 0.0))
        if 0.16 <= y_norm <= 0.42 and 0.10 <= x_norm <= 0.85:
            if re.fullmatch(r"[₹$€£]?\s*\d+(?:,\d{3})*(?:\.\d{1,2})?", txt) and (
                "₹" in txt or h >= 0.03 * img_h
            ):
                val = _clean_amount(txt)
                if val is not None:
                    amount_cands.append((-h, float(line["y"]), val))
    if amount_cands:
        amount_cands.sort()
        _, amount_y, amount = amount_cands[0]

    note: str | None = None
    completed_y: float | None = None
    for line in ordered:
        if re.fullmatch(r"Completed", str(line.get("text", "")).strip(), re.I):
            completed_y = float(line["y"])
            break

    if amount_y is not None and kind != "reward":
        for line in ordered:
            y = float(line["y"])
            if y <= amount_y + 15:
                continue
            if completed_y is not None and y >= completed_y - 10:
                break
            txt = str(line.get("text", "")).strip()
            lower = txt.lower()
            if not txt or "pay again" in lower or "split request" in lower:
                continue
            if lower.startswith("rewarded for"):
                continue
            note = txt
            break

    dt_match = re.search(
        r"(\d{1,2}\s+[A-Za-z]{3}\s+\d{4},\s*\d{1,2}:\d{2}\s*(?:am|pm))",
        full_text,
        re.I,
    )

    account = _extract_account(ordered, img_h)

    to_card = _below_anchor(
        ordered, r"^To\s*:", img_h=img_h, img_w=img_w, max_dy_ratio=0.025
    )
    from_card = _below_anchor(
        ordered, r"^From\s*:", img_h=img_h, img_w=img_w, max_dy_ratio=0.025
    )

    banking_name: str | None = None
    counterparty_bank: str | None = None

    if direction == "debit":
        banking_name = to_card
    elif direction == "credit" and kind != "reward":
        if from_card:
            m_bank = re.search(r"\(([^)]+)\)\s*$", from_card)
            if m_bank:
                counterparty_bank = m_bank.group(1).strip()
                banking_name = re.sub(r"\s*\([^)]+\)\s*$", "", from_card).strip()
            else:
                banking_name = from_card

    utr_raw = _below_anchor(
        ordered, r"UPI\s*reference\s*number", img_h=img_h, img_w=img_w, max_dy_ratio=0.05
    )
    utr_match = re.search(r"\b(\d{12})\b", utr_raw or "") or re.search(
        r"UPI\s*reference\s*number[:\s]*(\d{12})", full_text, re.I
    )

    tx_raw = _below_anchor(
        ordered, r"Google\s*transaction\s*ID", img_h=img_h, img_w=img_w, max_dy_ratio=0.05
    )
    tx_match = re.search(r"\b([A-Za-z0-9_-]{8,})\b", tx_raw or "")

    utr_required = kind != "reward"
    needs_review = (
        amount is None or party is None or (utr_required and utr_match is None)
    )

    return {
        "app": "gpay",
        "kind": kind,
        "direction": direction,
        "amount": amount,
        "party": party,
        "banking_name": banking_name,
        "counterparty_bank": counterparty_bank,
        "account": account,
        "note": note,
        "datetime": dt_match.group(1) if dt_match else None,
        "phonepe_tx_id": None,
        "gpay_tx_id": tx_match.group(1) if tx_match else None,
        "utr": utr_match.group(1) if utr_match else None,
        "needs_review": needs_review,
    }