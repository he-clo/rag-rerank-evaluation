try:
    import pymupdf as fitz
except ImportError:
    import fitz
import sys
import json


def blocks_to_paragraphs(blocks, page_h, page_w, y_gap=20):
    paras = []
    cur_text = ""
    cur_y0 = None
    cur_y1 = None

    for b in blocks:
        x0, y0, x1, y1, txt, bn, bt = b
        txt = txt.strip()
        if not txt:
            continue

        if cur_text == "":
            cur_text = txt
            cur_y0 = y0
            cur_y1 = y1
        else:
            y_distance = y0 - cur_y1
            is_new_line = y_distance <= y_gap and y_distance > -2

            if is_new_line:
                gap_before = cur_y1 - cur_y0
                if y_distance > gap_before * 0.3:
                    cur_text += "\n" + txt
                else:
                    if not cur_text.endswith(("-", "—")):
                        cur_text += " "
                    cur_text += txt
                cur_y1 = y1
            else:
                paras.append(cur_text.strip())
                cur_text = txt
                cur_y0 = y0
                cur_y1 = y1

    if cur_text.strip():
        paras.append(cur_text.strip())
    return paras


def extract_paragraphs_with_id(pdf_path):
    doc = fitz.open(pdf_path)
    out = []
    paragraph_id = 0

    for pi, page in enumerate(doc):
        page_h = page.rect.height
        blocks = [
            b for b in page.get_text("blocks", sort=True)
            if b[4].strip() and b[3] > 40 and b[1] < page_h - 40
        ]
        paras = blocks_to_paragraphs(blocks, page_h, page.rect.width, y_gap=20)
        for p in paras:
            if len(p.strip()) > 0:
                out.append({
                    "page": pi + 1,
                    "paragraphid": paragraph_id,
                    "text": p
                })
                paragraph_id += 1

    doc.close()
    return out


if __name__ == "__main__":
    file_path = sys.argv[2]
    data = extract_paragraphs_with_id(file_path)
    payload = json.dumps({"chunks": data}, ensure_ascii=False)
    sys.stdout.buffer.write(payload.encode("utf-8"))
    sys.stdout.buffer.flush()