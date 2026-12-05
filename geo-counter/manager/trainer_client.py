"""Клиент для менеджера: читает данные приложения «Тренировки» и отправляет команды.

Без сторонних библиотек (Python 3.8+). Настройки берутся из переменных окружения или файла .env рядом:
    TRAINER_URL=https://<ваш-сайт>/api/trainer
    TRAINER_KEY=<ключ из приложения: Настройки → Менеджер на компьютере → Копировать для .env>

Примеры:
    python trainer_client.py today
    python trainer_client.py snapshot > data.json
    python trainer_client.py command "Стас завтра не придёт, однократно"
    python trainer_client.py wait <id>
"""
import json
import os
import sys
import time
import urllib.request
from pathlib import Path


def _env():
    f = Path(__file__).with_name(".env")
    if f.exists():
        for line in f.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.strip().startswith("#"):
                k, v = line.split("=", 1)
                os.environ.setdefault(k.strip(), v.strip())
    return os.environ["TRAINER_URL"], os.environ["TRAINER_KEY"]


def _call(method, op, body=None, query=""):
    url, key = _env()
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(f"{url}?op={op}{query}", data=data, method=method)
    req.add_header("Authorization", "Bearer " + key)
    if data is not None:
        req.add_header("Content-Type", "application/json")
    with urllib.request.urlopen(req, timeout=30) as r:
        return json.loads(r.read().decode("utf-8"))


def snapshot():
    """{at, data}: в data поля today, tomorrow (текстом), incomeByMonth, cancelDays, quitClients, spends, data (сырые данные)."""
    return _call("GET", "snapshot")


def command(text):
    """Команда обычными словами, как помощнику в приложении. Выполнится, когда телефон выйдет на связь."""
    return _call("POST", "command", {"text": text})


def commands(status=None, id=None):
    q = (f"&status={status}" if status else "") + (f"&id={id}" if id else "")
    return _call("GET", "commands", query=q)


def wait(id, timeout=20 * 60, every=20):
    """Ждать результат команды (телефон забирает команды раз в минуту, если работает бот, иначе до 15 минут)."""
    end = time.time() + timeout
    while time.time() < end:
        c = commands(id=id)
        if c and c[0]["status"] != "new":
            return c[0]
        time.sleep(every)
    return None


if __name__ == "__main__":
    cmd = sys.argv[1] if len(sys.argv) > 1 else "today"
    if cmd == "snapshot":
        print(json.dumps(snapshot(), ensure_ascii=False, indent=2))
    elif cmd in ("today", "tomorrow"):
        print(snapshot()["data"].get(cmd, ""))
    elif cmd == "command":
        print(json.dumps(command(" ".join(sys.argv[2:])), ensure_ascii=False, indent=2))
    elif cmd == "wait":
        print(json.dumps(wait(sys.argv[2]), ensure_ascii=False, indent=2))
    elif cmd == "commands":
        print(json.dumps(commands(), ensure_ascii=False, indent=2))
    else:
        print(__doc__)
