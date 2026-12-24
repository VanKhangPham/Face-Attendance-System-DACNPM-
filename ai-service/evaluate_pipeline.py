"""Đo thật độ chính xác và tốc độ. Không có số giả lập: thiếu dữ liệu thì báo thiếu.

Độ chính xác lấy từ các lượt thử có nhãn do recognize_faces.py ghi (xem --help của file đó):
  python recognize_faces.py --threshold 0.5 --expected SV001   --session ngay1 --consent
  python recognize_faces.py --threshold 0.5 --expected Unknown --session ngay1 --consent
Nhấn SPACE để ghi mỗi lượt. Dùng --split validation để chọn ngưỡng, rồi --split test
(người/buổi khác) để báo cáo kết quả cuối.
"""
import argparse
import csv
from pathlib import Path
import sys
import time

import numpy as np

ROOT = Path(__file__).resolve().parent
THRESHOLDS = (0.30, 0.35, 0.40, 0.45, 0.50, 0.55, 0.60, 0.65, 0.70)


def load_trials(directory, split):
    trials = []
    for path in sorted(Path(directory).glob('*.csv')):
        with path.open(newline='', encoding='utf-8') as stream:
            trials += [row for row in csv.DictReader(stream) if row['split'] == split]
    return trials


def predict(row, threshold):
    """Same rule as match_embedding: high enough, and clearly ahead of the runner-up."""
    score = float(row['cosine'])
    if score < threshold:
        return None
    if row['runner_up_cosine'] and score - float(row['runner_up_cosine']) < float(row['margin']):
        return None
    return row['candidate']


def metrics(trials, threshold):
    """FAR: strangers accepted. FRR: students rejected. wrong: students taken for someone else."""
    scored = [row for row in trials if row['status'] == 'evaluated']
    strangers = [row for row in scored if row['expected'] == 'Unknown']
    students = [row for row in scored if row['expected'] != 'Unknown']

    def rate(count, total):
        return count / total if total else None

    guesses = [(row['expected'], predict(row, threshold)) for row in students]
    return dict(strangers=len(strangers), students=len(students), skipped=len(trials) - len(scored),
                far=rate(sum(predict(row, threshold) is not None for row in strangers), len(strangers)),
                frr=rate(sum(guess is None for _, guess in guesses), len(students)),
                wrong=rate(sum(guess not in (None, real) for real, guess in guesses), len(students)))


def percent(value):
    return 'chưa có' if value is None else f'{value * 100:.2f}%'


def report_accuracy(directory):
    for split, title in (('validation', 'dùng để chọn ngưỡng'), ('test', 'dùng để báo cáo')):
        trials = load_trials(directory, split)
        print(f'\n[ĐỘ CHÍNH XÁC] Tập {split} ({title})')
        if not trials:
            print('  Chưa có lượt thử nào. Xem hướng dẫn: python evaluate_pipeline.py --help')
            continue
        counts = metrics(trials, 0.5)
        print(f"  {counts['students']} lượt sinh viên đã đăng ký, {counts['strangers']} lượt người lạ, "
              f"{counts['skipped']} lượt bị loại trước khi so khớp (không tính vào FAR/FRR)")
        print('  Ngưỡng | FAR (nhận người lạ) | FRR (từ chối SV) | Nhận nhầm SV khác')
        for threshold in THRESHOLDS:
            item = metrics(trials, threshold)
            print(f"  {threshold:.2f}   | {percent(item['far']):>19} | {percent(item['frr']):>16} | {percent(item['wrong']):>17}")
        if min(counts['students'], counts['strangers']) < 100:
            print('  CẢNH BÁO: dưới 100 lượt mỗi loại, tỷ lệ chỉ mang tính tham khảo.')


def report_speed(runs):
    import cv2
    from insightface.data import get_image
    from insightface.utils.face_align import norm_crop
    from register_face import load_model
    app = load_model()
    # Sample photo bundled with InsightFace, at the webcam resolution used by the web client.
    frame = cv2.resize(get_image('t1'), (640, 480))
    detect, embed = [], []
    for run in range(runs + 3):
        start = time.perf_counter()
        _, landmarks = app.det_model.detect(frame, max_num=0, metric='default')
        middle = time.perf_counter()
        app.models['recognition'].get_feat(norm_crop(frame, landmarks[0], image_size=112))
        end = time.perf_counter()
        if run >= 3:  # The first runs include warm-up.
            detect.append((middle - start) * 1000)
            embed.append((end - middle) * 1000)
    total = np.add(detect, embed)
    print(f'\n[TỐC ĐỘ] {runs} lần đo trên CPU máy này, ảnh 640x480 (chưa gồm mạng và camera)')
    for name, values in (('Phát hiện khuôn mặt', detect), ('Trích xuất ArcFace', embed), ('Tổng', total)):
        print(f'  {name:<20}: trung vị {np.median(values):.1f} ms, p95 {np.percentile(values, 95):.1f} ms')


def main():
    if hasattr(sys.stdout, 'reconfigure'):
        sys.stdout.reconfigure(encoding='utf-8')
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--data', type=Path, default=ROOT / 'data' / 'validation')
    parser.add_argument('--runs', type=int, default=30, help='Số lần đo tốc độ; 0 để bỏ qua')
    args = parser.parse_args()
    report_accuracy(args.data)
    if args.runs > 0:
        report_speed(args.runs)


if __name__ == '__main__':
    main()
