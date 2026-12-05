"""Клиент для менеджера: BodyPassport (bodypassport.app), чтение и запись.

Без сторонних библиотек (Python 3.8+). Настройки из окружения или файла .env рядом:
    BP_URL=https://bodypassport.app/api/manager
    BP_KEY=<ключ: кабинет → Администрирование → Менеджер на компьютере → Новый ключ>

Примеры:
    python bp_client.py summary          # счётчики, участники, кабинет (быстро)
    python bp_client.py users            # участники и тарифы
    python bp_client.py stats 14         # события за 14 дней (воронка), не больше 30
    python bp_client.py feedback         # отзывы, NPS
    python bp_client.py cabinet          # клиенты и оценки кабинета (без фото)
    python bp_client.py setplan x@y.z pro 31            # тариф участника: start | pro | studio, дней
    python bp_client.py cmd retest name="Анна" date=2026-12-20
    python bp_client.py cmd client_add name="Иван Петров" complaints="болит колено"
    python bp_client.py cmd visit_add name="Анна" at=2026-12-10T17:00
    python bp_client.py cmd note name="Анна" text="перенесла на пятницу"
    python bp_client.py cmd client_update name="Анна" fields='{"phone":"+54..."}'
    python bp_client.py commands         # команды кабинету и их результаты

Команды кабинету (client_add, client_update, retest, visit_add, visit_done, note) выполняет кабинет
администратора, пока он открыт на телефоне или компьютере (проверка раз в минуту).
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


def post(what, body):
    url, key = _env()
    req = urllib.request.Request(f"{url}?a={what}", data=json.dumps(body).encode(), method="POST")
    req.add_header("Authorization", "Bearer " + key)
    req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.loads(r.read().decode("utf-8"))


def summary(days=14):
    return get("summary", days)


def setplan(who, plan, days=30):
    """who: email или id участника; plan: start | pro | studio."""
    b = {"plan": plan, "days": days}
    b["email" if "@" in who else "id"] = who
    return post("setplan", b)


def command(op, **args):
    """Команда кабинету, например command("retest", name="Анна", date="2026-12-20")."""
    return post("command", {"op": op, **args})


if __name__ == "__main__":
    what = sys.argv[1] if len(sys.argv) > 1 else "summary"
    if what == "setplan":
        print(json.dumps(setplan(sys.argv[2], sys.argv[3], int(sys.argv[4]) if len(sys.argv) > 4 else 30), ensure_ascii=False, indent=2))
        sys.exit()
    if what == "cmd":
        kv = dict(a.split("=", 1) for a in sys.argv[3:])
        if "fields" in kv:
            kv["fields"] = json.loads(kv["fields"])
        print(json.dumps(command(sys.argv[2], **kv), ensure_ascii=False, indent=2))
        sys.exit()
    days = int(sys.argv[2]) if len(sys.argv) > 2 else 30
    print(json.dumps(get(what, days), ensure_ascii=False, indent=2))
