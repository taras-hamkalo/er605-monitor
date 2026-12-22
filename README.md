# ER605 Monitor (Android · Kotlin + Jetpack Compose)

Мобільний Android-застосунок і API-колекція для моніторингу та базового керування роутером **TP-Link ER605 (Standalone mode)**, побудовані на основі карти внутрішнього API [`docs/er605-api-map.md`](docs/er605-api-map.md) (ER605 v2.20 · fw `2.3.1 Build 20251015 Rel.78291`).

## Що входить у проєкт

- **`api/er605-openapi.yaml`** — OpenAPI 3.1 специфікація протоколу ER605 (авторизація, read-ендпоінти та write-операції).
- **`api/er605-postman-collection.json`** — Postman v2.1 колекція з автоматичним pre-request скриптом для нестандартного RSA zero-padding шифрування пароля (`password + "_" + uptime`).
- **`app/`** — Android-застосунок на **Kotlin 2.0 + Jetpack Compose + Material 3** (Dynamic Color для Pixel 8a, `minSdk 26`, `targetSdk 35`).

### Реалізовані можливості

**Моніторинг (Read — `observed`):**
- **Огляд (Dashboard):** CPU по ядрах + графік історії (`cpu_log`), RAM, uptime, модель/прошивка, статус WAN-інтерфейсів і фізичних портів 1–5.
- **Трафік:** RX/TX (bps, pps, bytes) по інтерфейсах (`ifstat`) і по IP (`ipstats`) + автооновлення (5с / 10с / Вимк).
- **Клієнти:** об'єднаний список активних DHCP + ARP клієнтів із пошуком, перегляд статичних DHCP-резервацій та чорного списку MAC-фільтра.
- **VPN:** WireGuard інтерфейси й піри (RX/TX, endpoint, keepalive — `private_key` ніколи не відображається і не логується), IPsec SA, OpenVPN тунелі.
- **Журнал:** системні логи (`logger?form=loglist`) з пагінацією, фільтром за рівнем та пошуком.

**Керування (Write — `design-only`, із підтвердженнями та read-before-write):**
- **WAN:** Connect / Disconnect конкретного `wan_id`.
- **WireGuard:** вкл / викл пірів та інтерфейсів (із попереднім перечитуванням індексів).
- **Клієнти:** додавання / перемикання / видалення DHCP-резервацій, блокування / розблокування MAC і перемикач глобального MAC-фільтра.
- **Система:** очищення статистики трафіку (`clear`) та ізольований **Reboot** із подвійним підтвердженням (введення `REBOOT`; `factory` reset у коді не експонований взагалі).

### Безпека клієнта
- **TOFU HTTPS Certificate Pinning:** при першому підключенні до самопідписаного сертифіката ER605 показується SHA-256 відбиток для підтвердження; при зміні сертифіката — попередження про невідповідність.
- **Android Keystore (AES-256-GCM):** збережений пароль шифрується апаратним ключем, `allowBackup="false"`, `stok` і `private_key` ніколи не зберігаються на диск і вирізаються з логів (`SafeRedactor`).
- **Захист від lockout (`709`):** при коді `709` авто-повторів немає; авто-relogin виконується лише одноразово при `703`/`704`.

## Збірка та встановлення на Pixel 8a

```bash
# Запустити модульні тести протоколу
gradle testDebugUnitTest

# Зібрати debug APK
gradle assembleDebug

# Встановити на Pixel 8a через USB debugging
adb install -r app/build/outputs/apk/debug/app-debug.apk
```
