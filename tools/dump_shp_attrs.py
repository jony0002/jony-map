"""DBF 属性表对拍 dump（手机端 M1 验收用）。

从桌面端 TongshanForest 同源的 geopandas/pyogrio 读取 D:/data/test.shp
的属性子集，导出样本行 JSON 供 Android 工程的 JVM 对拍测试
（DbfDuipaiTest）逐值比对——验证自研 DbfReader 的解码结果与
geopandas 字节级一致。

用法：
    D:/Python312/python.exe tools/dump_shp_attrs.py

输出：app/src/test/resources/dbf_duipai_test.json
样本：前 50 行 + 随机 20 行(种子 42) + BEIZHU 为 TB_油茶 /
TB_优势树种为果树 的全部行（重复 spotId 回归样本）。
"""
import json
import os
import random
import sys

import numpy as np
import pandas as pd

SHP = r"D:/data/test.shp"
OUT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "test", "resources", "dbf_duipai_test.json")
COLS = ["OBJECTID", "BSM", "TBBH", "DLBM", "DLMC", "BEIZHU"]
TB_VALUES = {"TB:油茶", "TB:优势树种为果树"}  # SHP 原始值（冒号），清洗后即 TB_油茶 / TB_优势树种为果树


def norm(v):
    if v is None:
        return None
    if isinstance(v, float) and np.isnan(v):
        return None
    if isinstance(v, (np.integer,)):
        return int(v)
    if isinstance(v, (np.floating,)):
        return float(v)
    if pd.isna(v):
        return None
    return str(v)


def main():
    import geopandas as gpd

    gdf = gpd.read_file(SHP, include_fields=COLS)
    n = len(gdf)
    print(f"rows={n}")
    rng = random.Random(42)
    idx = set(range(50)) | set(rng.sample(range(n), 20))
    beizhu = gdf["BEIZHU"].tolist()
    tb_rows = [i for i, v in enumerate(beizhu) if v is not None and str(v).strip() in TB_VALUES]
    print(f"TB sample rows: {tb_rows}")
    idx |= set(tb_rows)
    rows = []
    for i in sorted(idx):
        rec = {"_index": i}
        for c in COLS:
            rec[c] = norm(gdf[c].iloc[i])
        rows.append(rec)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump({"rows": n, "samples": rows}, f, ensure_ascii=False, indent=1)
    print(f"dumped {len(rows)} samples -> {OUT}")


if __name__ == "__main__":
    sys.exit(main())
