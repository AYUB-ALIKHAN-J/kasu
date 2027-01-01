from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path
from typing import Any

import cv2

from parse_receipt import parse_receipt_lines


def _box_to_line(
    text: str, score: float, box: Any, img_w: int, img_h: int
) -> dict[str, Any]:
    pts = box.tolist() if hasattr(box, "tolist") else box
    x0 = float(min(p[0] for p in pts))
    y0 = float(min(p[1] for p in pts))
    x1 = float(max(p[0] for p in pts))
    y1 = float(max(p[1] for p in pts))
    h = max(0.0, y1 - y0)
    w = max(img_w, 1)
    hh = max(img_h, 1)
    return {
        "text": str(text),
        "conf": float(score),
        "x": x0,
        "y": y0,
        "x_norm": x0 / w,
        "y_norm": y0 / hh,
        "h": h,
        "h_norm": h / hh,
    }


class OcrBackend:
    def __init__(
        self,
        engine: str,
        det_model: str | None = None,
        rec_model: str | None = None,
        dict_path: str | None = None,
    ) -> None:
        self.engine = engine
        self._paddle = None
        self._rapid = None

        if engine == "paddle":
            from paddleocr import PaddleOCR

            self._paddle = PaddleOCR(
                lang="en",
                use_doc_orientation_classify=False,
                use_doc_unwarping=False,
                use_textline_orientation=False,
            )
        elif engine == "onnx":
            from rapidocr_onnxruntime import RapidOCR

            kwargs: dict[str, Any] = {}
            if det_model:
                kwargs["det_model_path"] = det_model
            if rec_model:
                kwargs["rec_model_path"] = rec_model
            if dict_path:
                kwargs["rec_keys_path"] = dict_path
            try:
                self._rapid = RapidOCR(**kwargs)
            except TypeError:
                self._rapid = RapidOCR()
        else:
            raise ValueError(f"Unsupported engine: {engine}")

    def extract(self, img_path: Path, img_w: int, img_h: int) -> list[dict[str, Any]]:
        lines: list[dict[str, Any]] = []
        if self.engine == "paddle" and self._paddle is not None:
            for res in self._paddle.predict(str(img_path)):
                for text, score, poly in zip(
                    res.get("rec_texts", []),
                    res.get("rec_scores", []),
                    res.get("rec_polys", []),
                ):
                    lines.append(_box_to_line(text, score, poly, img_w, img_h))
        elif self.engine == "onnx" and self._rapid is not None:
            result, _ = self._rapid(str(img_path))
            if result:
                for box, text, score in result:
                    lines.append(_box_to_line(text, score, box, img_w, img_h))
        lines.sort(key=lambda ln: (ln["y"], ln["x"]))
        return lines


def collect_images(inputs: list[str]) -> list[Path]:
    exts = {".jpg", ".jpeg", ".png", ".webp"}
    out: list[Path] = []
    for raw in inputs:
        p = Path(raw)
        if p.is_dir():
            out.extend(sorted(f for f in p.iterdir() if f.suffix.lower() in exts))
        elif p.exists():
            out.append(p)
        else:
            raise FileNotFoundError(f"Path not found: {raw}")
    return out


def cmd_run(args: argparse.Namespace) -> None:
    files = collect_images(args.inputs)
    if not files:
        print("No images found.", file=sys.stderr)
        sys.exit(1)

    backend = OcrBackend(
        engine=args.engine,
        det_model=args.det_model,
        rec_model=args.rec_model,
        dict_path=args.dict_path,
    )
    out_fh = open(args.jsonl_out, "w", encoding="utf-8") if args.jsonl_out else None
    try:
        for f in files:
            img = cv2.imread(str(f))
            if img is None:
                print(f"Skipping unreadable image: {f}", file=sys.stderr)
                continue
            img_h, img_w = img.shape[:2]
            lines = backend.extract(f, img_w=img_w, img_h=img_h)
            rec = parse_receipt_lines(lines, img_w=img_w, img_h=img_h)
            rec["_file"] = str(f)
            rec["_engine"] = args.engine
            if args.dump_lines:
                rec["_lines"] = lines
            if out_fh:
                out_fh.write(json.dumps(rec, ensure_ascii=False) + "\n")
            else:
                print(json.dumps(rec, indent=2, ensure_ascii=False))
    finally:
        if out_fh:
            out_fh.close()


def cmd_replay(args: argparse.Namespace) -> None:
    rows = []
    for line in Path(args.lines_jsonl).read_text(encoding="utf-8").splitlines():
        if not line.strip():
            continue
        src = json.loads(line)
        lines = src.get("_lines")
        if not lines:
            raise ValueError(f"No _lines in {src.get('_file')}; re-run with --dump-lines.")
        parsed = parse_receipt_lines(lines)
        parsed["_file"] = src.get("_file", "")
        parsed["_engine"] = src.get("_engine", "replay")
        rows.append(parsed)

    out_fh = open(args.jsonl_out, "w", encoding="utf-8") if args.jsonl_out else None
    try:
        for r in rows:
            if out_fh:
                out_fh.write(json.dumps(r, ensure_ascii=False) + "\n")
            else:
                print(json.dumps(r, indent=2, ensure_ascii=False))
    finally:
        if out_fh:
            out_fh.close()


def cmd_diff(args: argparse.Namespace) -> None:
    def load(path: str) -> dict[str, dict[str, Any]]:
        rows: dict[str, dict[str, Any]] = {}
        for line in Path(path).read_text(encoding="utf-8").splitlines():
            if not line.strip():
                continue
            r = json.loads(line)
            rows[Path(r["_file"]).name] = r
        return rows

    base = load(args.baseline)
    cand = load(args.candidate)
    core_fields = ["app", "kind", "direction", "amount", "account", "datetime", "phonepe_tx_id"]
    total = len(set(base) | set(cand))
    exact = 0
    for name in sorted(set(base) | set(cand)):
        b, c = base.get(name, {}), cand.get(name, {})
        diffs = {k: (b.get(k), c.get(k)) for k in core_fields if b.get(k) != c.get(k)}
        if b.get("dedup_key") != c.get("dedup_key"):
            diffs["dedup_key"] = (b.get("dedup_key"), c.get("dedup_key"))
        if not diffs:
            exact += 1
            print(f"[OK]   {name}")
        else:
            print(f"[DIFF] {name}: {diffs}")
    print(f"\nCore parity: {exact}/{total} exact.")


def main() -> None:
    parser = argparse.ArgumentParser(description="Clean Python-only UPI OCR & parser harness.")
    sub = parser.add_subparsers(dest="cmd", required=True)

    p_run = sub.add_parser("run", help="Run OCR + parsing over images.")
    p_run.add_argument("inputs", nargs="+")
    p_run.add_argument("--engine", choices=["paddle", "onnx"], default="paddle")
    p_run.add_argument("--det-model", default=None)
    p_run.add_argument("--rec-model", default=None)
    p_run.add_argument("--dict-path", default=None)
    p_run.add_argument("--jsonl-out", default=None)
    p_run.add_argument("--dump-lines", action="store_true")
    p_run.set_defaults(func=cmd_run)

    p_replay = sub.add_parser("replay", help="Replay parser on dumped _lines JSONL.")
    p_replay.add_argument("lines_jsonl")
    p_replay.add_argument("--jsonl-out", default=None)
    p_replay.set_defaults(func=cmd_replay)

    p_diff = sub.add_parser("diff", help="Diff two JSONL outputs.")
    p_diff.add_argument("baseline")
    p_diff.add_argument("candidate")
    p_diff.set_defaults(func=cmd_diff)

    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()