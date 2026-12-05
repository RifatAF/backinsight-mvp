# Подключение «Тренировок» к менеджеру

Телефон ↔ сайт bodypassport.app на Cloudflare (`/api/trainer`, данные в R2) ↔ менеджер в VS Code.

## 1. Сайт
Файлы `api/trainer.js` и строка в `worker/index.js` лежат в репозитории `rifat`, ветка `claude/geo-workout-counter-393eu5`.
Их нужно влить в `main`: оттуда GitHub Actions сам выкладывает сайт на Cloudflare. Хранилище R2 уже подключено.

## 2. Телефон
Настройки → «Менеджер на компьютере» → впишите адрес сайта (`bodypassport.app`) → «Подключить».
Ниже появится «✓ … данные отправлены». Затем «Копировать для .env».

## 3. Менеджер
Положите `trainer_client.py` в проект менеджера, рядом создайте `.env` и вставьте скопированное:
```
TRAINER_URL=https://bodypassport.app/api/trainer
TRAINER_KEY=...
```
Добавьте `.env` в `.gitignore`: ключ даёт доступ к расписанию и деньгам.

Из кода:
```python
from trainer_client import snapshot, command, wait
s = snapshot()["data"]          # today, tomorrow, incomeByMonth, cancelDays, quitClients, spends, data
print(s["today"])
c = command("Стас на постоянку понедельник 17:00")
print(wait(c["id"])["result"])  # что сделал телефон
```
Из терминала: `python trainer_client.py today`, `python trainer_client.py command "Анна завтра не придёт"`.

Любой язык: обычные HTTP-запросы с заголовком `Authorization: Bearer <ключ>`:
- `GET  /api/trainer?op=snapshot` — данные;
- `POST /api/trainer?op=command` с `{"text": "..."}` — команда обычными словами (как помощнику в приложении, выполняется сразу);
- `GET  /api/trainer?op=commands&id=<id>` — статус и результат команды.

## Когда обновляется
Телефон отправляет данные и забирает команды при открытии приложения, раз в 15 минут в фоне
и раз в минуту, пока работает Telegram-бот. Ключи Telegram, Gemini, Bybit в снимок не попадают.

## Сменить ключ
Настройки → «Новый ключ»: старый перестаёт работать, данные на сайте стираются и отправляются заново.

## BodyPassport (bodypassport.app)

Менеджер видит всё о BodyPassport только на чтение: участников и тарифы, статистику, отзывы и сводку вашего кабинета (клиенты и оценки без фото).

1. Войдите в кабинет под aypovrifat@gmail.com → Администрирование → «Менеджер на компьютере».
2. Поставьте галочку «Отправлять сводку кабинета» (сводка обновляется при каждом открытии кабинета, не чаще раза в 10 минут).
3. «Новый ключ»: строки `BP_URL` и `BP_KEY` скопируются, вставьте их в `.env` менеджера.
4. Проверка: `python bp_client.py summary`.

«Отключить» удаляет ключ и сводку с сервера. Промпт для менеджера: `PROMPT.md`.
