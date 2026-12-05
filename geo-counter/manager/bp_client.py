"""Клиент для менеджера: всё о BodyPassport (bodypassport.app) только на чтение.

Без сторонних библиотек (Python 3.8+). Настройки из окружения или файла .env рядом:
    BP_URL=https://bodypassport.app/api/manager
    BP_KEY=<ключ: кабинет → Администрирование → Менеджер на компьютере → Новый ключ>

Примеры:
    python bp_client.py summary          # всё сразу: счётчики, участники, статистика, отзывы, кабинет
    python bp_client.py users            # участники и тарифы
    python bp_client.py stats 30         # события за 30 дней (воронка)
    python bp_client.py feedback         # отзывы, NPS
    python bp_client.py cabinet          # клиенты и оценки кабинета (без фото)
"""
import json
import os
import sys
import urllib.request
from pathlib import Path


def _env():
    f = Path(__file__).with_name(".env")
    if f.exists():
        for line in f.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.strip().startswith("#"):
                k, v = line.split("=", 1)
                os.environ.setdefault(k.strip(), v.strip())
    return os.environ.get("BP_URL", "https://bodypassport.app/api/manager"), os.environ["BP_KEY"]


def get(what="summary", days=30):
    url, key = _env()
    req = urllib.request.Request(f"{url}?a={what}&days={days}")
    req.add_header("Authorization", "Bearer " + key)
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode("utf-8"))


def summary(days=30):
    return get("summary", days)


if __name__ == "__main__":
    what = sys.argv[1] if len(sys.argv) > 1 else "summary"
    days = int(sys.argv[2]) if len(sys.argv) > 2 else 30
    print(json.dumps(get(what, days), ensure_ascii=False, indent=2))
