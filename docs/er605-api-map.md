# TP-Link ER605: карта внутрішнього API вебінтерфейсу

**Пристрій:** ER605 v2.20 · прошивка 2.3.1 Build 20251015 Rel.78291 · **Знято:** 2026-12-22
**Режим доказів:** `observed` для читання; `design-only` (з JS вебінтерфейсу, не виконувалось) для запису.

## 1. Головне

- Це **недокументований внутрішній API** вебінтерфейсу, а не публічний контракт. Карта дійсна для цієї моделі й прошивки.
- Прочитано 197 endpoint-ів методом `get`: **186 з `error_code: 0`**, 11 з помилкою (див. §6). Жодного запису не виконувалось.
- Транспорт простий: `POST`, form-urlencoded, у полі `data` лежить JSON. **Тіла не шифруються**; шифрується лише пароль на логіні.
- Для авторизації потрібні **дві речі разом**: `stok` в URL і cookie сесії.
- **HTTP-статус не показує помилку**: прострочений токен повертає `200` і `error_code: "704"`.
- Частина `get` віддає **секрети відкритим текстом** (позначено 🔒 у Додатку A).

## 2. Протокол

```http
POST https://<router>/cgi-bin/luci/;stok=<TOKEN>/admin/<module>?form=<form>
Content-Type: application/x-www-form-urlencoded
Cookie: <сесійна cookie>

data={"method":"get","params":{}}        (значення data — URL-encoded)
```

```json
{ "id": 1, "result": { }, "others": { "max_rules": 0 }, "error_code": "0" }
```

| Поле | Значення |
|---|---|
| `result` | Об'єкт або масив; може бути відсутнім |
| `others` | Метадані: ліміти (`max_rules`), пагінація, довідники. Є не завжди |
| `error_code` | **Рядок**, `"0"` = успіх |

**Перевірено на `sys_status?form=cpu_num` (observed):**

| Варіант | Результат |
|---|---|
| `data=…` + `stok` + cookie | `0` |
| Без cookie | `704` |
| Невалідний `stok` (перевірено на `time?form=settings`) | `704` |
| Тіло як `application/json` | `1014` |
| Старий стиль `operation=read` | `1014` (але `/locale?form=lang` приймає саме його) |

`Content-Type` відповіді — `text/html` або `text/plain`, хоча всередині JSON. HTTP-клієнт має парсити JSON незалежно від заголовка.

## 3. Авторизація

1. `POST /cgi-bin/luci/;stok=/locale?form=lang`, тіло `operation=read` → `result.uptime`, `result.model`. *(observed)*
2. `POST /cgi-bin/luci/;stok=/login?form=login`, `{"method":"get"}` → `result.password` = `[n, e]`, публічний ключ RSA в hex. *(observed; порядок `[n, e]` — з JS)*
3. Пароль: `RSA(password + "_" + uptime)`. Padding — **не PKCS#1**: текст доповнюється нулями праворуч до довжини ключа. Результат — hex, доповнений зліва нулями до 256 символів. *(з JS)*
4. `POST …/login?form=login`, `{"method":"login","params":{"username":"…","password":"<hex>"}}` → `result.stok` (32 символи) і cookie. *(з JS; тіло запиту не перехоплювалось)*
5. Logout: запис на `/admin/system?form=logout`. *(з JS)*

`uptime` змінюється, тому кроки 1–4 треба робити щоразу заново, а не кешувати зашифрований пароль.

### Коди помилок (тексти з вебінтерфейсу)

| Код | Значення | Що робити апці |
|---|---|---|
| `0` | Успіх | - |
| `404` | Операція не вдалась. UI також підставляє його, коли `error_code` немає | Загальна помилка |
| `700` | Логін не вдався; у відповіді є `failureCount`, `attemptsAllowed` | Показати залишок спроб |
| `701` / `702` | Невірний логін / пароль | Помилка форми |
| `703` / `704` | Сесія прострочена | Повторний логін |
| `705` | Без змін | Не вважати збоєм |
| `709` | Перевищено ліміт спроб входу | **Не робити auto-retry** |
| `710` | Конфлікт користувача; є `logined_user`, `logined_ip`, `logined_mac` | Діалог вибору |
| `711` | Увійшов хтось інший | Повідомити і вийти на логін |
| `1001` / `1002` / `1003` | Запис існує / не існує / не додано | Помилка форми |
| `1014` | Недопустима операція: невірний формат або метод | Помилка клієнта |

## 4. Операції запису (design-only, не виконувались)

| Дія | Тіло `data` |
|---|---|
| Зберегти форму | `{"method":"set","params":{…поля…}}` |
| Додати рядок | `{"method":"add","params":{"index":0,"old":"add","new":{…},"key":"add"}}` |
| Змінити рядок | `{"method":"set","params":{"index":N,"old":{…},"new":{…},"key":"<key>"}}` |
| Видалити | `{"method":"delete","params":{"key":"k1,k2","index":"0,1"}}` |
| Очистити статистику | `{"method":"clear"}` |
| WAN connect / disconnect | `/admin/interface_wan?form=connect` (або `disconnect`), `{"params":{"wan_id":1}}` |

- **Рядки адресуються за `index` + `key`, а `old` передає попередній стан.** Якщо список змінився між читанням і записом, є ризик змінити або видалити не той рядок. Перечитуйте список перед кожним записом.
- `index` і `key` у прикладі `add` різняться між сторінками (десь `"place":"add"`). Точне тіло треба зняти окремо для кожної операції, яку реалізує апка.

**Руйнівні:** `reboot` і `factory` на `/admin/firmware?form=config`; `rollback` — зі сторінки оновлення прошивки, його endpoint (`form=config` чи `form=upgrade`) не підтверджено. `firmware?form=config` приймає і `get`, тож помилка в одному слові має дуже різні наслідки. Потрібні окремі методи клієнта і підтвердження в UI.

## 5. З чого почати апку

| Екран | Endpoint (`/admin/…`) |
|---|---|
| Dashboard | `sys_status?form=all_usage`, `interface?form=status2`, `firmware?form=upgrade`, `time?form=settings` (`run` = uptime, с) |
| Трафік | `ifstat?form=list`, `ipstats?form=list` |
| Клієнти | `dhcps?form=client`, `arplist?form=getlist` |
| WAN | `online?form=online`, `interface_wan?form=status` + `wan_id`, `interface_wan?form=wanmode` |
| Порти | `switch?form=state` |
| VPN | `wireguard?form=peers`, `ipsec?form=ipsec_sa`, `openvpn?form=openvpn_tunnel` |
| Журнал | `logger?form=loglist`, `params: {"page_num":1,"page_size":50}` |
| Доступні функції | `GET menu?form=advanced_menu` — дерево розділів пристрою |

## 6. Знахідки, що впливають на клієнт

| # | Спостереження | Наслідок | Режим |
|---|---|---|---|
| 1 | Порожній список приходить як `{}`, а непорожній як `[…]`; інколи `result` взагалі немає | Строга десеріалізація (Codable, kotlinx, Moshi) впаде на порожніх даних. Потрібен tolerant-декодер | observed |
| 2 | Без обов'язкового параметра сервер дає `500` і **Lua-текст помилки**, а не JSON | Обробляти non-JSON; `wan_id` передавати завжди | observed |
| 3 | Boolean має щонайменше п'ять форм: `"on"/"off"`, `"0"/"1"`, `"enable"/"disable"`, `"yes"/"no"`, `true/false` | Мапінг на рівні кожного поля | observed |
| 4 | Числа бувають і числом, і рядком (`port` — рядок, `maxleases` — число) | Не припускати тип | observed |
| 5 | `wireguard?form=wireguard` віддає `private_key`; `quick_setup?form=wanconfig` — `password` WAN | Не логувати, не кешувати, не слати в crash-репорти | observed |
| 6 | `stok` передається в URL | Потрапляє в логи проксі й аналітику: вирізати | observed |
| 7 | RSA без padding, сертифікат самопідписаний | Захист тримається на TLS: потрібен pinning або trust-on-first-use | з JS / observed |
| 8 | Коди `710`/`711` свідчать про конфлікт сесій | Апка й веб можуть викидати одне одного. **Перевірити** | design-only |
| 9 | 197 послідовних викликів тривали близько 3 хв; паралельно працював UI | Не опитувати все підряд; кешувати, обмежити частоту | observed |

**Не прочитано (11):** `1014` — `administration?form=remote`, `isolation?form=isolation`, `quick_setup?form=lanconfig` (імовірно, не підтримуються цією моделлю); `500` — `logical_wan` (імовірно, потрібен `id` логічного WAN, а їх на пристрої не створено), `mac_setting?form=macconfig`, `ipv6?form=wan_ipv6_6rd`, `ipv6?form=wan_ipv6_dslite`, `ipv6_pd?form=wan_pd_prefix`.

## 7. Обмеження

- **Порожні розділи.** Багато списків (NAT, ACL, IPsec, L2TP, OpenVPN) на пристрої порожні, тож форму рядка видно лише з Додатка B.
- **Типи виведено з одного знімка.** Поле може мати інші значення в інших режимах (PPPoE, LTE, IPv6).
- **Не перевірено:** запис, час життя сесії, ліміт спроб, паралельні сесії, поведінка після reboot.
- **Розділ `outbound-traffic`** (меню QoS) не зіставлено зі сторінкою: імовірно, це Vue-маршрут `/qos-traffic`.

---

## Додаток A. Каталог читання (observed)

`{"method":"get","params":{}}`. Значення замасковано: `str`, `number`, `numstr` (число в рядку), `ipv4`, `cidr`, `mac`, `''` (порожньо). Літерали на кшталт `"on"` — значення на момент зняття, а не повний перелік. 🔒 — є поля облікових даних або ключів.

### Стан і моніторинг

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `diagnose?form=setting` | 0 | `{ssh_port_switch:"off",ssh_port:numstr,ssh_l3_enable:"on"}` |
| `ifstat?form=list` | 0 | `[{rx_bytes:number,tx_bytes:number,zone:str,tx_pps:number,tx_bps:number,rx_pps:number,rx_bps:number,rx_pkts:number,tx_pkts:number,interface:str}]` |
| `ifstat?form=switch` | 0 | `{status:"on"}` |
| `ipstats?form=list` | 0 | `{} +{others:{max_rules:number}}` |
| `ipstats?form=setting` | 0 | `{status:"on",mask:ipv4,ip:ipv4}` |
| `logger?form=loglist` | 0 | `[{type:str,key:number,level:str,content:str,time:str}] +{others:{page_num:number,total_log:number,max_rules:number}}` |
| `logger?form=setting` | 0 | `{module:str,log_send:"off",send_server:ipv4,refresh:"on",module_switch:"off",.name:str,level_switch:"on",.anonymous:boolean,enable:"on",level:str,.type:str,serverip:ipv4}` |
| `session_limits?form=monitor` | 0 | `{} +{others:{max_rules:number}}` |
| `session_limits?form=rule_list` | 0 | `{} +{others:{max_rules:number}}` |
| `session_limits?form=status` | 0 | `{status:"off"}` |
| `status?form=rps` | 0 | `['']` |
| `status?form=temperature` | 0 | `{cpu_temp:''}` |
| `sys_status?form=all_usage` | 0 | `{cpu_log:{core1:[number],core3:[number],core2:[number],core4:[number]},mem_usage:{mem:number},cpu_usage:{core1:number,core3:number,core2:number,core4:number}}` |
| `time?form=dst` | 0 | `{.name:str,endDateMin:"0",dstStatus:"true",dateTimeOffset:numstr,endMonth:numstr,startWeekday:"0",recurringTimeOffset:numstr,endMin:"0",dstMode:"1",endHour:numstr,startHour:numstr,.type:str,startDateDay:"1",startDateMonth:numstr,startCount:numstr,endDateDay:"1",startMin:"0",startDateHour:"1",endDateMonth:numstr,modeCountry:"1",endWeekday:"0",startMonth:numstr,endCount:numstr,startDateMin:"0",endDateHour:"1",.anonymous:boolean}` |
| `time?form=settings` | 0 | `{type:"auto",lte_block_ntp:"0",ntp_svr2:ipv4,date:str,run:number,timezone:numstr,time:str,day:str,ntp_svr1:str}` |

### WAN / LAN / інтерфейси

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `dhcps?form=client` | 0 | `[{leasetime:str,name:str,macaddr:mac,ipaddr:ipv4,interface:str}]` |
| `dhcps?form=iptv` | 0 | `{mld_version:"1",igmp_version:numstr,mld_interface:str,igmp_interface:str,mld_enable:"off",igmp_enable:"on"}` |
| `dhcps?form=lan` | 0 | `{dhcp_mode:str,enable:"on",ipaddr:ipv4,relay_enable:"off",netmask:ipv4,ipaddr_start:ipv4,vlanid:"1",default:number,dhcp_opts:{},leasetime:numstr,name:str,maxleases:number,ipaddr_end:ipv4,mode:str,isolation:"off",cid:number} +{others:{vlantable:[numstr],max_rules:number}}` |
| `dhcps?form=reservation` | 0 | `[{mac:mac,note:str,id:"1",ip:ipv4,bind:"0",dhcp_option_bind:"off",ip_bind:"on",enable:"on",interface:str}] +{others:{max_rules:number}}` |
| `dns_server?form=list` | 0 | `{}` |
| `interface?form=status` | 0 | `{normal:[{t_proto:str,rx_max_speed:str,t_label:str,t_name:str,max_speed:str,tx_max_speed:str}],vpn:{}}` |
| `interface?form=status1` | 0 | `{normal:[{t_proto:str,t_name:str,t_type:str,t_label:str}],vpn:{}}` |
| `interface?form=status2` | 0 | `{normal:[{t_proto:"static",ipaddr:ipv4,dns2:ipv4,t_type:str,macaddr:mac,t_linktype:"static",dns1:ipv4,t_label:str,netmask:ipv4,gateway:ipv4,t_name:str,t_isup:boolean,second_conn:boolean}],vpn:{}}` |
| `interface?form=status3` | 0 | `{normal:[{t_proto:"static",ipaddr:ipv4,dns2:ipv4,t_type:str,macaddr:mac,t_linktype:"static",dns1:ipv4,t_label:str,netmask:ipv4,gateway:ipv4,t_name:str,t_isup:boolean,second_conn:boolean}],vpn:{}}` |
| `interface?form=wan_ip` | 0 | `-` |
| `interface_wan?form=alias` | 0 | `{} +{others:[{ip:str}]}` |
| `interface_wan?form=proto` | 0 | `{wan_id:"1",proto:str} ⟵ params.wan_id=1` |
| `interface_wan?form=status` | 0 | `{ipaddr:ipv4,dns2:ipv4,gateway:ipv4,t_isup:boolean,dns1:ipv4,netmask:ipv4} ⟵ params.wan_id=1` |
| `interface_wan?form=wanconfig` | 0 | `{option51:'',option12:'',vlanTag:number,vlantable:["1"],vlanid:numstr,bandwidth:numstr,wan_id:"1",hostname:'',mpds_allow:"1",uplink:numstr,dns1:ipv4,option50:'',option61:'',qosTag:"0",downlink:numstr,option60:'',option55:[numstr],proto:"dhcp",option28:'',dns2:ipv4,unicast:"off",mtu:numstr} ⟵ params.wan_id=1` |
| `interface_wan?form=wanmode` | 0 | `{new_wan_number:number,wan_numbers:["1"],wanmode:numstr,wan_names:[{type:numstr,logical:numstr,index:numstr,name:str,logical_num:number}],wanjump:number,rate:{1:numstr,2:numstr,3:numstr,4:numstr,5:numstr},wanmax:number,singlewan:number}` |
| `iptv_hw?form=setting` | 0 | `{internet_vid:"0",ipphone_vprio:"0",action:str,cfg_changed:boolean,enable:"off",wan_ports:[{type_num:numstr,type:"1",index:numstr,name:str}],lan_ports:[{type_num:numstr,type:numstr,index:numstr,value:str,name:str}],wan_port:"1",internet_tag:"off",iptv_vid:"0",internet_vprio:"0",qos_iptv_compatible:"no",iptv_vprio:"0",mode:str,wait_time:numstr,ipphone_vid:"0"}` |
| `ipv6?form=lan_ipv6` | 0 | `[{name:str,proto:str,vlanid:"1",address:str}] +{others:{wan_infos:[{ifname:str,pri_dns:str,isup:boolean,ip6addrs:{},wnumber:numstr,enable:"off",ip6addr:str,macaddr:mac,ip6gw:str,snd_dns:str,t_label:str}],wan_protos:{WAN1:{type:'',prefix:'',prefixlen:number},WAN2:{type:'',prefix:'',prefixlen:number}}}}` |
| `ipv6?form=wan_ipv6_6rd` | 500 | `nonjson 242` |
| `ipv6?form=wan_ipv6_dslite` | 500 | `nonjson 242` |
| `ipv6?form=wan_ipv6_dynamic` | 0 | `{pri_dns:str,static_pridns:'',duid:str,dns_mode:str,link_local_address:str,prefix:'',ip6addr:str,snd_dns:str,link_status:str,conntype:str,conn_status:str,ip_config:"auto",dyn_pridns:str,ip_mode:str,dyn_snddns:str,static_snddns:'',pd_size:''}` |
| `ipv6?form=wan_ipv6_pass` | 0 | `{link_status:str,type:'',conn_status:str,conntype:str}` |
| `ipv6?form=wan_ipv6_pppoe` 🔒 | 0 | `{static_pridns:'',duid:str,dns_mode:str,username:'',link_local_address:'',ip6addr:str,link_status:str,specific_ip:'',conn_status:str,ip_mode:str,conntype:str,password:'',pppshare_supp:"0",ip_config:"auto",dyn_pridns:str,pppshare:"0",dyn_snddns:str,static_snddns:'',pd_size:''}` |
| `ipv6?form=wan_ipv6_protos` | 0 | `[{name:str,value:str}]` |
| `ipv6?form=wan_ipv6_static` | 0 | `{ip6mask:'',pri_dns:'',mtu:numstr,conntype:str,ip6addr:'',link_status:str,ip6gw:'',snd_dns:'',conn_status:str}` |
| `ipv6?form=wan_ipv6_status` | 0 | `{enable:"off",conntype:str} +{others:{lan_infos:[{name:str,proto:str,vlanid:"1",address:str}],wan_infos:[{ifname:str,pri_dns:str,isup:boolean,ip6addrs:{},wnumber:numstr,enable:"off",ip6addr:str,macaddr:mac,ip6gw:str,snd_dns:str,t_label:str}]}}` |
| `ipv6?form=wan_ipv6_tunnel` | 0 | `{pri_dns:'',link_status:str,netmask:ipv4,dns_mode:str,conntype:str,conn_status:str,gateway:ipv4,snd_dns:'',tunnel_addr:str,ipaddr:ipv4}` |
| `ipv6?form=wanv6_status_info` | 0 | `[{ifname:str,pri_dns:str,isup:boolean,ip6addrs:{},wnumber:numstr,enable:"off",ip6addr:str,macaddr:mac,ip6gw:str,snd_dns:str,t_label:str}]` |
| `ipv6_pd?form=pd_list` | 0 | `{} +{others:{max_rules:number}}` |
| `ipv6_pd?form=pd_switch` | 0 | `{pd_server:"disable",pd_wans:{}}` |
| `ipv6_pd?form=wan_pd_prefix` | 500 | `nonjson 265` |
| `isolation?form=isolation` | 1014 | `-` |
| `logical_wan?form=bandwidth` | 0 | `{}` |
| `logical_wan?form=logical_wan` | 0 | `{} +{others:{newwan:boolean,vlantable:[numstr]}}` |
| `logical_wan?form=proto` | 500 | `nonjson 255` |
| `logical_wan?form=status` | 500 | `nonjson 255` |
| `logical_wan?form=untag_interface` | 500 | `nonjson 255` |
| `logical_wan?form=wanconfig` | 500 | `nonjson 255` |
| `mac_setting?form=macconfig` | 500 | `nonjson 249` |
| `mac_setting?form=vmacconfig` | 0 | `{}` |
| `quick_setup?form=lanconfig` | 1014 | `-` |
| `quick_setup?form=status` | 0 | `[{errcode:number,lan_id:'',wan_id:number,wan_type:number}]` |
| `quick_setup?form=wanconfig` 🔒 | 0 | `{settings:[{wan_id:number,proto:str,username:str,password:numstr}],wanMaxNum:number,wanNum:["1"],wan_names:[{type:numstr,logical:numstr,index:numstr,name:str,logical_num:number}]}` |
| `switch?form=mirror` | 0 | `{state:"off",mirrorport:numstr,ports:["1"],mode:str,mirroredports:["1"]}` |
| `switch?form=para` | 0 | `[{port_state:"on",port:numstr,flowcontrol:"off",max_speed:str,negotiation_mode:"auto"}]` |
| `switch?form=state` | 0 | `[{state:str,port:numstr,flowcontrol:"off",speed:str,phy_type:str,duplex:str}]` |
| `usbmodem?form=isplist` 🔒 | 0 | `{location42:{location_name:str,isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location363:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location220:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location367:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location308:{location_name:str,isp0:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:'',dial_num:str,password:str,isp_name:str}},location44:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location61:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location21:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location383:{location_name:str,isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location180:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location80:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location122:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location141:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location280:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location140:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp11:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp10:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:'',dial_num:'',password:str,isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location340:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location302:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location4:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location360:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location181:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location361:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location320:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location341:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:str,apn:'',dial_num:str,password:str,isp_name:str}},location366:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp10:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:numstr,apn:str,dial_num:str,password:str,isp_name:str}},location382:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:"true",apn:str,dial_num:str,password:"true",isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location22:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location1:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location241:{isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location100:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location261:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location301:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location43:{location_name:str,isp0:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location305:{location_name:str,isp0:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location0:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location364:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp7:{username:str,apn:str,dial_num:str,password:str,isp_name:str},location_name:str,isp6:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location163:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location420:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location421:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location304:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location403:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location365:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location402:{isp14:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp7:{username:str,apn:str,dial_num:str,password:str,isp_name:str},location_name:str,isp16:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp15:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp11:{username:str,apn:str,dial_num:str,password:'',isp_name:str},isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp13:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp12:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp10:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location3:{location_name:str,isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location401:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location20:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location400:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:'',dial_num:str,password:str,isp_name:str}},location240:{location_name:str,isp2:{username:str,apn:str,dial_num:str,password:numstr,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location120:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location380:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location200:{location_name:str,isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location244:{location_name:str,isp0:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location81:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location101:{location_name:str,isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location162:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp4:{username:'',apn:str,dial_num:'',password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location24:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location121:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location160:{isp21:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp19:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp18:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp14:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp16:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp17:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp25:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp12:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp22:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp23:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp11:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp15:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp20:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp13:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp24:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp10:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location40:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location202:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location60:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location260:{location_name:str,isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location300:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location362:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location242:{location_name:str,isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location303:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location164:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp12:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp11:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp10:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location23:{location_name:str,isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp6:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:numstr,isp_name:str},isp1:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location201:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location41:{isp14:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:str,apn:str,dial_num:str,password:str,isp_name:str},location_name:str,isp16:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp5:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp15:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp11:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp9:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp13:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp12:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp10:{username:'',apn:'',dial_num:str,password:'',isp_name:str}},location262:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location161:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp7:{username:'',apn:str,dial_num:str,password:'',isp_name:str},location_name:str,isp6:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp2:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp1:{username:str,apn:'',dial_num:str,password:str,isp_name:str},isp3:{username:'',apn:'',dial_num:str,password:'',isp_name:str}},location2:{isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp4:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp7:{username:str,apn:str,dial_num:str,password:str,isp_name:str},location_name:str,isp6:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp8:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp3:{username:'',apn:str,dial_num:str,password:'',isp_name:str}},location404:{location_name:str,isp5:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp6:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp2:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp0:{username:str,apn:str,dial_num:str,password:str,isp_name:str},isp4:{username:'',apn:'',dial_num:str,password:'',isp_name:str},isp3:{username:str,apn:str,dial_num:str,password:str,isp_name:str}},location221:{location_name:str,isp0:{username:'',apn:str,dial_num:str,password:'',isp_name:str},isp1:{username:'',apn:str,dial_num:str,password:'',isp_name:str}}}` |
| `usbmodem?form=modemset` 🔒 | 0 | `{ifname:str,targetvid:numstr,ispindex:"0",setisp:"auto",username:str,connectstatus:"0",apn:str,authentype:"0",proto:"dhcp",option28:'',downlink:numstr,seconddns:ipv4,dial_num:str,primarydns:ipv4,pinlock:"0",modeswitch:"1",option12:'',message1:numstr,pincode:numstr,cport:str,dport:str,connectmode:"auto",ispstatus:'',option61:'',uplink:numstr,option60:'',option55:[numstr],targetpid:numstr,option50:'',option51:'',defaultpid:numstr,password:str,mtu:numstr,defaultvid:numstr,manualdns:"false",modemstatus:"0",message2:numstr,pdp_type:'',locindex:"0"}` |
| `vlansetting?form=linktype` | 0 | `[{type:str,port:numstr}]` |
| `vlansetting?form=portsettinglist` | 0 | `[{pvid:"1",users:[str],type:str,group:[str],port:numstr,vlans:["1"],tag:"1"}]` |
| `vlansetting?form=porttype` | 0 | `[{ltype:str}]` |
| `vlansetting?form=vlanmax` | 0 | `{max:numstr,reserve:numstr}` |
| `vlansetting?form=vlansettinglist` | 0 | `[{qinq:'',ports:"1",desc:str,mod:'',name:str,child:'',prio:'',vlan:numstr,users:str}] +{others:{totalNum:number,max_rules:number}}` |

### Об'єкти (групи, розклади)

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `country_group?form=cfg` | 0 | `- +{others:{max_group:number}}` |
| `fqdn?form=domaingroup` | 0 | `[{.name:str,.type:str,name:str,flag:str,ref:"0",domains:str,.anonymous:boolean}] +{others:{max_group_domain:numstr,max_group:number}}` |
| `fqdn?form=domaingroup_address` | 0 | `{} +{others:{max_domain:numstr}}` |
| `ipgroup?form=ipgroup_list` | 0 | `[{.name:str,.type:str,name:str,flag:str,ref:numstr,comment:str,.anonymous:boolean,rule_scope:str}]` |
| `ipgroup?form=ipgroup_reservation` | 0 | `[{.name:str,.type:str,name:str,flag:str,ref:numstr,comment:str,.anonymous:boolean,rule_scope:str}] +{others:{max_group:number}}` |
| `ipgroup?form=ipscope_list` | 0 | `[{.name:str,type:str,comment:str,scope_mask:cidr,flag:str,name:str,.type:str,scope:cidr,.anonymous:boolean}]` |
| `ipgroup?form=ipscope_reservation` | 0 | `[{.name:str,type:str,comment:str,scope_mask:cidr,flag:str,name:str,.type:str,scope:cidr,.anonymous:boolean}] +{others:{max_user:number}}` |
| `ippool?form=pool_list` | 0 | `{} +{others:{max_rules:number}}` |
| `ipv6group?form=ipv6group_list` | 0 | `[{.name:str,.type:str,name:str,flag:str,ref:"0",comment:str,.anonymous:boolean,rule_scope:[str],label:str,uniq_id:str}]` |
| `ipv6group?form=ipv6group_reservation` | 0 | `[{.name:str,.type:str,name:str,flag:str,ref:"0",comment:str,.anonymous:boolean,rule_scope:[str],label:str,uniq_id:str}] +{others:{max_group:number}}` |
| `ipv6group?form=ipv6scope_list` | 0 | `[{.name:str,type:str,comment:str,scope_mask:str,scope:str,name:str,.type:str,flag:str,.anonymous:boolean}]` |
| `ipv6group?form=ipv6scope_reservation` | 0 | `[{.name:str,type:str,comment:str,scope_mask:str,scope:str,name:str,.type:str,flag:str,.anonymous:boolean}] +{others:{max_user:number}}` |
| `service?form=service` | 0 | `[{.name:str,.anonymous:boolean,comment:str,code:numstr,flag:"0",ref:"0",sport:str,.type:str,name:str,dport:str,type:numstr,proto:str}] +{others:{max_rules:number}}` |
| `time_mngt?form=timeobj` | 0 | `[{type:str,entry_name:str,slots:str,note:str}] +{others:{max_rules:number}}` |
| `time_mngt?form=timeobj_list` | 0 | `[{entry_name:str}]` |

### NAT, маршрутизація, QoS

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `balance?form=balance_basic` | 0 | `{special_state:"off",balance_state:"off"}` |
| `balance?form=balance_global` | 0 | `{global_state:"on"}` |
| `balance?form=interface` | 0 | `[{balance:"1",t_label:str,interface:str}]` |
| `balance?form=line_backup` | 0 | `[{state:"on",slave_iface:str,t_master_label:[str],master_iface:[str],t_slave_label:str,timeobj:str,mode:str,submode:str}] +{others:{max_rules:number}}` |
| `nat?form=alg` | 0 | `{h323:"on",pptp:"on",ipsec:"on",l2tp:"off",tftp:"off",sip:"on",ftp:"on"}` |
| `nat?form=dmz` | 0 | `{} +{others:{max_rules:number}}` |
| `nat?form=dnat` | 0 | `{} +{others:{max_rules:numstr}}` |
| `nat?form=one_nat` | 0 | `{} +{others:{max_rules:number}}` |
| `nat?form=pt` | 0 | `{} +{others:{max_rules:number}}` |
| `nat?form=vs` | 0 | `{} +{others:{max_rules:number}}` |
| `online?form=interface` | 0 | `[{t_label:str,interface:str}]` |
| `online?form=online` | 0 | `[{state:"down",dns:ipv4,t_label:str,gateway:ipv4,mode:str,index:number,interface:str}]` |
| `online?form=state` | 0 | `[{state:"down",t_label:str,index:number,interface:str}]` |
| `ospf?form=advertise_cfg` | 0 | `{always:"disable",metric_type:numstr,metric:"1",originate:"disable"}` |
| `ospf?form=global` | 0 | `{status:"off"}` |
| `ospf?form=interface` | 0 | `[{ip_mask:cidr,transmit:"1",auto_type:"0",mtu_ignore:"0",retransmit:numstr,passive:"0",ns:str,priority:"1",interface:str,interface_eth:str,event:"0",state:"0",working:"off",default:"1",db_filter:"0",hello:numstr,cost:numstr,dead:numstr,network_type:"1"}]` |
| `ospf?form=lsdb` | 0 | `-` |
| `ospf?form=neighbor` | 0 | `-` |
| `ospf?form=network` | 0 | `{}` |
| `ospf?form=ospf_cfg` | 0 | `{rfc_compatible:"disable",spf_hold_init:numstr,max_path:numstr,spf_delay:numstr,distance:numstr,passive_def:"disable",spf_hold_max:numstr}` |
| `policy_route?form=policy_route` | 0 | `{} +{others:{max_rules:number}}` |
| `qos?form=global` | 0 | `{.name:str,.type:str,qos_threshold:"0",threshold_enable:"off",bandwidth:number,.anonymous:boolean,qos_enable:"off",interface:[str]}` |
| `qos?form=rule` | 0 | `{} +{others:{max_rules:number}}` |
| `qos_ctl?form=bandwidth` | 0 | `[{.name:str,.anonymous:boolean,others:numstr,class1:numstr,ack:"disable",udpEnable:"disable",wan_status:"disable",direction:str,inbound:numstr,class2:numstr,name:str,status:"disable",outbound:numstr,.type:str,class3:numstr}]` |
| `qos_ctl?form=class` | 0 | `{} +{others:{max_rules:number}}` |
| `qos_ctl?form=dscp` | 0 | `[{name:str,value:numstr}]` |
| `qos_ctl?form=status` | 0 | `{voip:{outbound:number,inbound:number},class2:{outbound:number,inbound:number},class1:{outbound:number,inbound:number},others:{outbound:number,inbound:number},class3:{outbound:number,inbound:number}}` |
| `qos_ctl?form=voip` | 0 | `{status:"disable"}` |
| `rip?form=enable_cfg` | 0 | `{enable:"off"}` |
| `rip?form=interface_cfg` | 0 | `[{split_horizon_mode:str,authen_mode:str,ipaddress:ipv4,receive_version:str,status:"down",interface_eth:str,send_version:str,interface:str}]` |
| `rip?form=network` | 0 | `{}` |
| `routing?form=static_routing` | 0 | `{} +{others:{max_rules:number}}` |
| `routing?form=system_routetbl` | 0 | `[{t_label:str,metric:"0",gateway:ipv4,mask:ipv4,dest:ipv4,interface:str}]` |

### Безпека і фільтрація

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `access_ctl?form=acl_inner` | 0 | `{} +{others:{max_rules:number}}` |
| `access_ctl?form=acl_wireless` | 0 | `{} +{others:{max_ssid:number}}` |
| `arplist?form=getlist` | 0 | `[{mac:mac,status:"0",ipaddr:ipv4,interface:str}] +{others:{max_rules:number}}` |
| `arplist?form=getzone` | 0 | `[{dev:str,t_label:str,zone:str}]` |
| `dos_defense?form=logenable` | 0 | `{enable:"off"}` |
| `dos_defense?form=settings` | 0 | `{ping_large_len:numstr,tcp_winnuke:"on",ipopt_timestamp:"on",ipopt_stream:"on",ping_death:"on",ipopt_noop:"on",tcp_noflag:"on",ping_wan:"on",ping_large:"off",ip_frag:"on",ipopt_record_route:"on",ip_option:"on",tcp_fin_syn:"on",ipopt_loose_route:"on",ipopt_strict_route:"on",ipopt_secure:"on",tcp_fin_noack:"on",tcp_scan_reject:"off",icmp_timestamp:"on"}` |
| `dpi?form=dpi_app` | 0 | `[{name:str,category:str,id:numstr,category_id:numstr,app_id:numstr,description:str}]` |
| `dpi?form=dpi_category` | 0 | `[{id:numstr,name:str}]` |
| `dpi?form=dpi_filter` | 0 | `{}` |
| `dpi?form=dpi_log` | 0 | `{app_log:[],app_block_log:[],category_block_log:[],category_log:[]}` |
| `dpi?form=dpi_restriction` | 0 | `{}` |
| `dpi?form=dpi_rule` | 0 | `{}` |
| `dpi?form=dpi_setting` | 0 | `{switch:"off",log_switch:"off"}` |
| `dpi?form=lan_list` | 0 | `[{network_name:str,network_id:str}]` |
| `flood_defense?form=settings` | 0 | `{udp_conn_en:"on",icmp_conn_en:"on",icmp_src_en:"on",icmp_conn_lim:numstr,udp_conn_lim:numstr,tcp_src_en:"on",udp_src_lim:numstr,udp_src_en:"on",tcp_src_lim:numstr,icmp_src_lim:numstr,tcp_conn_lim:numstr,tcp_conn_en:"on"}` |
| `imb?form=bind_list` | 0 | `[{mac:mac,note:str,ipaddr:ipv4,zone:str,enable:"on",bind:"1",t_label:str,place:number,id:"0"}] +{others:{max_rules:number}}` |
| `imb?form=enable` | 0 | `{garp:"off",imb_pass:"off",send_interval:numstr,log_enable:"off",enable:"on",interface:[str]}` |
| `mac_filter?form=black_list` | 0 | `{} +{others:{max_rules:number}}` |
| `mac_filter?form=mode` | 0 | `{enable:"off",filter_mode:str,interfaces:[str],host_mac:mac}` |
| `mac_filter?form=white_list` | 0 | `{} +{others:{max_rules:number}}` |
| `url_filter?form=enable` | 0 | `{enable:"1"}` |
| `url_filter?form=url_list` | 0 | `{} +{others:{max_rules:number}}` |
| `web_security?form=global_enable` | 0 | `{state:"off"}` |
| `web_security?form=rule_list` | 0 | `{} +{others:{max_num_per_rule:number,max_rules:number}}` |
| `webfilter?form=webfilter_global` | 0 | `{enable:"off"}` |
| `webfilter?form=webfilter_list` | 0 | `{} +{others:{max_rules:number}}` |
| `websort?form=websort_list` | 0 | `{} +{others:{max_num_per_rule:number,max_rules:number}}` |

### VPN

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `gre?form=overipsec` | 0 | `{}` |
| `ipsec?form=conn` | 0 | `{}` |
| `ipsec?form=failover_group` | 0 | `{}` |
| `ipsec?form=ipsec_sa` | 0 | `{}` |
| `l2tp?form=client` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `l2tp?form=global` | 0 | `{vpn_to_internet:"off",lcpechointerval:numstr,l2tphellointerval:numstr,netbios_passthrough:"off"}` |
| `l2tp?form=server` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `l2tp?form=tunnelinfo` | 0 | `{}` |
| `openvpn?form=client_standalone` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `openvpn?form=openvpn_tunnel` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `openvpn?form=server_standalone` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `pppox?form=usermanager` | 0 | `{} +{others:{l2tp_max_session:number,l2tp_max:number,all_max:number,pptp_max:number,pppoe_max:number,pptp_max_session:number}}` |
| `pptp_client?form=client_list` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `pptp_global?form=global` | 0 | `{vpn_to_internet:"off",lcpechointerval:numstr,netbios_passthrough:"off",pptphellointerval:numstr}` |
| `pptp_server?form=server_enable` | 0 | `{} +{others:{server_list_max:number,client_list_max:number}}` |
| `pptp_tunnel?form=pptp_tunnel` | 0 | `{}` |
| `wireguard?form=peers` | 0 | `[{.name:str,.anonymous:boolean,tx_packet:number,id:"1",endpoint_port:numstr,.type:str,tx:number,endpoint:str,public_key:str,rx:number,rx_packet:number,status:"off",alive_time:numstr,allowed_address:cidr,interface:"1"}] +{others:{max_rules:number}}` |
| `wireguard?form=wireguard` 🔒 | 0 | `[{.name:str,.anonymous:boolean,mtu:numstr,id:"1",rx_packet:"0",rx:str,tx:str,local_ipaddr:ipv4,private_key:str,name:str,tx_packet:"0",status:"on",public_key:str,listen_port:numstr,.type:str}] +{others:{max_rules:number}}` |

### Портал і користувачі

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `freeStrategy?form=strategy_list` | 0 | `{} +{others:{max_rules:number}}` |
| `global_ldap?form=profiles` | 0 | `{}` |
| `ldap?form=profiles` | 0 | `{}` |
| `sessmngr?form=sessmngr` | 0 | `- +{others:{max_rules:number}}` |
| `usermngr?form=usermngr` | 0 | `{} +{others:{bandwidth:number,max_rules:number}}` |
| `wportal?form=portal_wireless` | 0 | `{}` |
| `wportal?form=wportal` | 0 | `{auth_port:numstr,https_redirect:"on"} +{others:{max_rules:number}}` |

### Сервіси

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `cmxddns?form=cmxddns` | 0 | `{} +{others:{max_rules:number}}` |
| `customddns?form=customddns` | 0 | `{} +{others:{max_rules:number}}` |
| `dnsproxy_security?form=cache_list` | 0 | `-` |
| `dnsproxy_security?form=cache_setup` | 0 | `{switch:"on",ttl:''}` |
| `dnsproxy_security?form=dns_override` | 0 | `{switch:"off",interface:{}}` |
| `dnsproxy_security?form=dnssec_setup` | 0 | `{switch:"off",action:str,server1:ipv4,server2:ipv4}` |
| `dnsproxy_security?form=doh_global` | 0 | `{switch:"off"}` |
| `dnsproxy_security?form=doh_servers` | 0 | `[{.name:str,.type:str,name:str,custom:"0",id:numstr,status:"off",.anonymous:boolean,server:str}] +{others:{max_rules:number}}` |
| `dnsproxy_security?form=dot_global` | 0 | `{switch:"off"}` |
| `dnsproxy_security?form=dot_servers` | 0 | `[{.name:str,.anonymous:boolean,id:numstr,name:str,custom:"0",server1:ipv4,status:"off",.type:str,server2:ipv4,server:[ipv4]}] +{others:{max_rules:number}}` |
| `dynddns?form=dynddns` | 0 | `{} +{others:{max_rules:number}}` |
| `mdns?form=lan_list` | 0 | `[{id:"1",name:str,vlanid:"1"}]` |
| `mdns?form=mdns` | 0 | `{switch:"0",lan_list:[],forward_rules:[]}` |
| `mdns?form=rules` | 0 | `[{description:str,server_network:[str],id:"0",service:[str],client_network:[str]}]` |
| `mdns?form=service_type` | 0 | `[{type:"0",domain:[str],name:str}]` |
| `noipddns?form=noipddns` | 0 | `{} +{others:{max_rules:number}}` |
| `phddns?form=phddns` | 0 | `{} +{others:{max_rules:number}}` |
| `reboot_schedule?form=reboot_schedule` | 0 | `[{.name:str,.anonymous:boolean,day_of_week:"0",day_of_month:number,next_execute:str,status:"off",name:str,minute:numstr,timing_type:"1",hour:numstr,.type:str,id:numstr}] +{others:{max_rules:number}}` |
| `upnp?form=server_rule` | 0 | `{}` |
| `upnp?form=upnp_global` | 0 | `{state:"off",external_iface:{},server_iface:[str]}` |

### Система

| Endpoint (`/admin/…`) | Код | Форма `result` |
|---|---|---|
| `administration?form=account` | 0 | `{new_acc:'',new_pwd:[str],old_acc:'',cfm_pwd:[str],old_pwd:[str]}` |
| `administration?form=management` | 0 | `{web_timeout:number,enable_https:"on",referer_check:"off",redirect_https:"on",https_port:numstr,port_list:[numstr],auth_port:numstr,http_port:numstr}` |
| `administration?form=remote` | 1014 | `-` |
| `auto_backup?form=auto_backup` | 0 | `{path:'',enable:"off",retention:'',hour:"0",config:"off",minute:"0",uuid:'',timing_type:"1",invalid_path:number,log:"off",max_num_of_files:''}` |
| `controllerSettings?form=cloudBase` | 0 | `{cloud_management:"off",connection_status:str}` |
| `controllerSettings?form=privacyPolicy` | 0 | `{enable:"off"}` |
| `firmware?form=upgrade` | 0 | `{hardware_version:str,model:str,sn:numstr,totalTime:number,rebootTime:number,firmware_version:str}` |
| `folder_sharing?form=tree` | 0 | `{}` |
| `remote_mngt?form=remote_mngt` | 0 | `{} +{others:{max_rules:number}}` |
| `snmp?form=snmp` 🔒 | 0 | `{username:'',password:'',snmp_v3_en:"off",snmp_v1_v2_en:"off",sys_location:str,get_source:ipv4,sys_name:str,sys_contact:str}` |

## Додаток B. Поля форм за сторінками (design-only)

Витягнуто з JS. Набори полів прив'язані до **сторінки**, а не до конкретного endpoint-а; частина полів — лише для показу (`t_label`, `connState`). `prompt|add|delete` означає, що таблиця підтримує додавання й видалення.

| Сторінка UI | Набори полів (розділені **/**) | Операції таблиці/кнопок |
|---|---|---|
| `access_control.html` | name,value **/** name,policy,service,iptype,zone,is_src,dst_domain,is_dst,src,dest,srcIf,destIf,ssid_src,ssid_dest,time,user,states,src_country,src_country_group,dst_country,dst_country_group **/** name,policy,service,iptype,zone,is_src,dst_domain_test,dst_domain,is_dst,src,dest,srcIf,destIf,ssid_src,ssid_dest,time,user,t_label,states,src_country,src_country_group,dst_country,dst_country_group | `prompt\|add\|delete` |
| `account_config.html` | ssh_port,http_port,https_port,web_timeout,redirect_https,enable_https,referer_check | - |
| `account_mngt.html` | username,password,confirm **/** old_acc,old_pwd,new_acc,new_pwd,cfm_pwd | - |
| `alg.html` | ftp,tftp,h323,pptp,sip,ipsec | - |
| `appflow_statistics.html` | name,count | `clear` |
| `application_filter.html` | id,name,comment,rule_id | `add\|delete` |
| `application_list.html` | id,name,category,description | - |
| `arp_list.html` | reachable_time **/** ipaddr,mac,interface,status | - |
| `arp_scan.html` | ipstart,ipend **/** ip,mac,state,interface | `set` |
| `assign_restriction.html` | switch,log_switch **/** id,network_id,network_name,filter_name,filter_id,subnet,vlan **/** network_id,filter_id | `add\|delete` |
| `attack-defense.html` | enable **/** tcp_conn_en,tcp_conn_lim,udp_conn_en,udp_conn_lim,icmp_conn_en,icmp_conn_lim,tcp_src_en,tcp_src_lim,udp_src_en,udp_src_lim,icmp_src_en,icmp_src_lim **/** ip_frag,tcp_noflag,tcp_scan_reject,ping_death,ping_large,ping_large_len,ping_wan,icmp_timestamp,tcp_winnuke,tcp_fin_syn,tcp_fin_noack,ip_option,ipopt_secure,ipopt_loose_route,ipopt_strict_route,ipopt_record_route,ipopt_stream,ipopt_timestamp,ipopt_noop | - |
| `balance_basic.html` | special_state,balance_state,use_iface **/** global_state | - |
| `cmxddns.html` | interface,name,passwd,interval,enable,connState,domain,t_label **/** interface,name,passwd,interval,enable | `prompt\|add\|delete` |
| `controller_setting.html` | connection_status,cloud_management **/** inform_url | - |
| `country_group.html` | name,value **/** name,countries | `prompt\|add\|delete` |
| `custom_ddns.html` | update_url **/** interface,name,passwd,interval,enable,connState,domain,t_label **/** interface,name,passwd,domain,interval,enable | `prompt\|add\|delete` |
| `dhcp_client.html` | interface,name,macaddr,ipaddr,leasetime,bind | - |
| `dhcp_lan_settings_standalone.html` | igmp_enable,igmp_version,igmp_interface,mld_enable,mld_version,mld_interface **/** id,name,code,type,value **/** default,name,ipaddr,netmask,mode,isolation,vlanid,igmp_snooping,enable,ipaddr_start,ipaddr_end,leasetime,gateway,domain,pri_dns,snd_dns,option2,option42,next_server,option60,option66,option67,option138,option150,option159,option160,option176,option242,option252,dhcp_mode,relay_enable,relay_server_ipaddr **/** cid,default,name,ipaddr,netmask,mode,isolation,vlanid,igmp_snooping,enable,ipaddr_start,ipaddr_end,leasetime,gateway,domain,pri_dns,snd_dns,option2,option42,next_server,option60,option66,option67,option138,option150,option159,option160,option176,option242,option252,old_ipaddr,dhcp_mode,relay_enable,relay_server_ipaddr,dhcp_opts | `prompt\|add\|delete` |
| `dhcp_static.html` | option60,option66,option138,option150,option159,option160,option176,option242 **/** interface,mac,ip_bind,ip,dhcp_option_bind,option60,option66,option138,option150,option159,option160,option176,option242,note,enable,bind **/** interface,mac,ip_bind,ip,dhcp_option_bind,option60,option66,option138,option150,option159,option160,option176,option242,note,enable,bind,id **/** file **/** mac,ip,network,error_code,status,res,description,export_to_ip_mac_binding | `export\|import\|search\|prompt\|add\|delete;generate;upload` |
| `dia_info.html` | ssh_port_switch,ssh_port | `download` |
| `diagnostic.html` | count,pktsize **/** ttl **/** type,ipaddr,ipaddr_ping,ipaddr_trace,iface_ping,iface_trace,count,pktsize,ttl,finish,my_result | - |
| `disable_nat.html` | name,interface,lan_network,comment,status | `prompt\|add\|delete` |
| `dns_cache.html` | switch,ttl **/** domain,ttl,ip | - |
| `dns_doh.html` | switch **/** id,name,server,status,custom | `add\|delete` |
| `dns_dot.html` | switch **/** id,name,server1,server2,status,custom | `add\|delete` |
| `dns_override.html` | switch,server1,server2,interface | - |
| `dns_server.html` | id,status,name,domain,aliases,type,dns_server,ip_addrs,ipv6_addrs,cname,lan_networks | `prompt\|add\|delete` |
| `dnssec.html` | switch,server1,server2,action **/** domain,type,dns_server **/** name,type,ip,verify | `clear` |
| `domain_address.html` | flag,name,domainName,comment | `prompt\|add\|delete` |
| `domain_group.html` | flag,name,domains,comment | `prompt\|add\|delete` |
| `dynddns.html` | interface,name,passwd,interval,enable,connState,domain,t_label **/** interface,name,passwd,domain,interval,enable | `prompt\|add\|delete` |
| `firmware_backuprestore.html` | archive | `backup;restore` |
| `firmware_upgrade.html` | image,firmware_version,hardware_version | `firmware` |
| `google_ldap_profiles.html` | name,path,hasBranch,branches **/** certFile **/** filter,name,cn,base,status,type,host,port,dn,password,cid | `upload;prompt\|add\|delete` |
| `gre_overipsec.html` | name,bindif,remote_gateway,ipsec_encryption,pre_shared_key,local_subnet,remote_subnet,local_gre_ip,remote_gre_ip,status | `prompt\|add\|delete` |
| `ifstat.html` | status **/** interface,tx_bps,rx_bps,tx_pps,rx_pps,tx_bytes,rx_bytes,tx_pkts,rx_pkts | - |
| `imb.html` | enable,garp,imb_pass,send_interval,log_enable,interface **/** ipaddr,mac,zone,note,enable,uniq_name,bind **/** ipaddr,mac,zone,note,enable,uniq_name,place,bind,t_label | `prompt\|add\|delete` |
| `interface_mac.html` | name,id **/** name,mac | - |
| `interface_wan_standalone.html` | option28,option50,option51,option55,option60,option61_type,option61 **/** proto,server,ipaddr,netmask,gateway,dns1,dns2 **/** t_isup,t_type,proto,ipaddr,netmask,gateway,hostname,flowcontrol,negotiation_mode,username,password,t_dialtype,t_linktype,t_timeobj,lcpechointerval,lcpechofailure,service,mtu,mru,mss_clamping_type,mss_clamping_value,dns1,dns2,uplink,downlink,authserver,authdomain,vlanTag,vlanid,qosTag,unicast,auto,url,v6plus,option28,option50,option51,option55,option60,option61_type,option61 **/** id,enable,ip | `load;add` |
| `ip_stats.html` | status,ip,mask **/** addr,tx_bps,rx_bps,tx_pps,rx_pps,tx_bytes,rx_bytes,tx_pkts,rx_pkts | - |
| `ipgroup_address.html` | flag,name,type,scope,scope_mask,comment | `prompt\|add\|delete` |
| `ipgroup_group.html` | flag,name,rule_scope,comment | `prompt\|add\|delete` |
| `ippool.html` | name,start_ip,end_ip | `prompt\|add\|delete` |
| `ipsec_sa.html` | name,spi,direction,tunnel,flows,encapsule,ah_auth_alg,esp_auth_alg,encapsule_alg | - |
| `ipsec_tunnel.html` | specific_ip **/** name,pmode,vpn_type,choose_device_as,remote_peer,local_binding,networktype,custom_network,local_network,remote_network,psk,dns1,dns2,status,ike_version,ike_proposal_1,ike_proposal_2,ike_proposal_3,ike_proposal_4,exchange_mode,connection_type,config_mode,ip_pool,local_id_type,local_id_value,remote_id_type,remote_id_value,ikelifetime,dpd_enable,dpd_interval,mode,ph2_proposal_1,ph2_proposal_2,ph2_proposal_3,ph2_proposal_4,pfs,lifetime **/** name,pmode,vpn_type,choose_device_as,remote_peer,local_binding,networktype,custom_network,local_network,remote_network,psk,dns1,dns2,status,ike_version,ike_proposal_1,ike_proposal_2,ike_proposal_3,ike_proposal_4,exchange_mode,connection_type,config_mode,ip_pool,local_id_type,local_id_value,remote_id_type,remote_id_value,ikelifetime,dpd_enable,dpd_interval,mode,ph2_proposal_1,ph2_proposal_2,ph2_proposal_3,ph2_proposal_4,pfs,lifetime,group_name **/** id,name,primary_policy,second_policy,auto_failback,time_out,status | `prompt\|add\|delete` |
| `iptv.html` | internet_tag,internet_vprio **/** ipphone_vid,ipphone_vprio **/** iptv_vid,iptv_vprio **/** mciptv_vid,mciptv_vprio,mciptv_enable **/** enable,mciptv_enable,internet_tag,internet_vprio,ipphone_vid,ipphone_vprio,iptv_vid,iptv_vprio,mciptv_vid,mciptv_vprio,wan_ports,lan_ports,wan_port,mode | - |
| `ipv6.html` | enable **/** conntype **/** ip6addr,prefix,pri_dns,snd_dns,ip_config,ip_mode,pd_size,dns_mode,dyn_pridns,dyn_snddns,static_pridns,static_snddns,duid,link_local_address **/** ip6addr,ip6mask,ip6gw,pri_dns,snd_dns,mtu **/** username,password,dns_mode,dyn_pridns,dyn_snddns,static_pridns,static_snddns,ip6addr,pppflag,pppshare,ip_config,ip_mode,pd_size,specific_ip,duid,link_local_address **/** ipaddr,netmask,gateway,tunnel_addr,dns_mode,pri_dns,snd_dns **/** ip_mode,ipv4_mask_len,6rd_prefix,6rd_prefix_len,relay_ipv4_addr **/** snd_conn,dynamic_ip6addr,dynamic_prefix,dynamic_pri_dns,dynamic_snd_dns,dynamic_ip_config,dynamic_ip_mode,dynamic_dns_mode,dynamic_dyn_pridns,dynamic_dyn_snddns,dynamic_static_pridns,dynamic_static_snddns,static_ip6addr,static_ip6gw,static_pri_dns,static_snd_dns,static_mtu,pppoe_username,pppoe_password,pppoe_dns_mode,pppoe_static_pridns,pppoe_static_snddns,pppoe_ip6addr,pppoe_ip_mode,pppoe_ip_config,pppoe_specific_ip **/** pass **/** pd_size **/** dyn_pridns,dyn_snddns **/** static_pridns,static_snddns **/** ipv4_mask_len,6rd_prefix,6rd_prefix_len,relay_ipv4_addr **/** dynamic_ip6addr,dynamic_prefix,dynamic_pri_dns,dynamic_snd_dns,dynamic_ip_config,dynamic_ip_mode,dynamic_dns_mode,dynamic_dyn_pridns,dynamic_dyn_snddns,dynamic_static_pridns,dynamic_static_snddns **/** static_ip6addr,static_ip6gw,static_pri_dns,static_snd_dns,static_mtu **/** pppoe_username,pppoe_password,pppoe_dns_mode,pppoe_static_pridns,pppoe_static_snddns,pppoe_ip6addr,pppoe_ip_mode,pppoe_ip_config,pppoe_specific_ip **/** dynamic_ip_config,dynamic_ip_mode,dynamic_dns_mode,dynamic_dyn_pridns,dynamic_dyn_snddns,dynamic_static_pridns,dynamic_static_snddns **/** dynamic_dyn_pridns,dynamic_dyn_snddns **/** dynamic_static_pridns,dynamic_static_snddns **/** pppoe_ip_mode,pppoe_ip_config,pppoe_specific_ip,pppoe_static_pridns,pppoe_static_snddns **/** pppoe_static_pridns,pppoe_static_snddns | `renew;release;connect;disconnect` |
| `ipv6_lan.html` | dhcpv6_dns1,dhcpv6_dns2 **/** dhcpv6_addr,dhcpv6_prefixlen **/** dhcpv6_start,dhcpv6_end **/** dhcpv6_release,dhcpv6_dns,dhcpv6_address **/** slaac_prefix **/** slaac_zone,slaac_prefixid,slaac_addr_prefix **/** slaac_dns1,slaac_dns2 **/** slaac_type,slaac_dns,slaac_address **/** rdnss_prefix **/** rdnss_zone,rdnss_prefixid,rdnss_addr_prefix **/** rdnss_dns1,rdnss_dns2 **/** rdnss_type,rdnss_dns,rdnss_address **/** passthrough_zone **/** name,vlanid,proto,dhcpv6_addr,dhcpv6_prefixlen,dhcpv6_start,dhcpv6_end,dhcpv6_release,dhcpv6_dns,dhcpv6_dns1,dhcpv6_dns2,dhcpv6_address,slaac_type,slaac_prefix,slaac_zone,slaac_prefixid,slaac_dns,slaac_dns1,slaac_dns2,slaac_address,rdnss_type,rdnss_prefix,rdnss_zone,rdnss_prefixid,rdnss_dns,rdnss_dns1,rdnss_dns2,rdnss_address,passthrough_zone,address,ra_status,ra_priority,ra_valid_lifetime,ra_prefer_lifetime **/** pd_server,pd_wans **/** id,pd_lan,pd_wan,prefix,new_prefix,new_prefixlen,prefix_id,link_addr,duid **/** pd_lan,pd_wan,prefix,new_prefix,new_prefixlen,prefix_id,link_addr,duid | `prompt;add\|delete` |
| `ipv6group_address.html` | flag,name,ip,type,scope,scope_mask,ip,mask,comment | `prompt\|add\|delete` |
| `ipv6group_group.html` | flag,name,rule_scope,comment | `prompt\|add\|delete` |
| `isp_upgrade.html` | isp_profile | `upgrade` |
| `l2tp_client.html` | tunnelname,username,password,lns,outif,ipsecenc,presharekey,workmode,remotesubnet,uplink,downlink,enable,balance **/** tunnelname,username,password,lns,outif,ipsecenc,presharekey,workmode,remotesubnet,uplink,downlink,enable,balance,t_outif_label | `prompt\|add\|delete` |
| `l2tp_global.html` | lcpechointerval,l2tphellointerval,netbios_passthrough,vpn_to_internet | - |
| `l2tp_server.html` | bindif,ipsecenc,presharekey,networktype,custom_network,local_network,enable,authtype,ldap_profile,ippool,ms_dns1,ms_dns2,netmode,maxsessions,remotesubnet **/** bindif,ipsecenc,presharekey,networktype,custom_network,local_network,enable,authtype,ldap_profile,ippool,ms_dns1,ms_dns2,netmode,maxsessions,remotesubnet,t_label | `prompt\|add\|delete` |
| `l2tp_tunnel.html` | name,isserver,username,localip,remoteip,ourtid,peertid,ourcid,peercid,localpppip,remotepppip,remotehostname,ifname,dns | `prompt\|refresh` |
| `ldap_profiles.html` | filter,name,cn,base,group,status,type,host,port,ssl,dn,password **/** name,path,hasBranch,branches | `prompt\|add\|delete` |
| `line_backup.html` | master_iface,slave_iface,mode,timeobj,state **/** master_iface,slave_iface,mode,timeobj,state,t_master_label,t_slave_label | `prompt\|add\|delete` |
| `logic_wan_mode.html` | wan_id,name,vlanid,vlanTag,enable | `prompt\|add\|delete` |
| `logical_wan_setting.html` | option28,option50,option51,option55,option60,option61_type,option61 **/** proto,server,ipaddr,netmask,gateway,dns1,dns2 **/** id,wan_id,name,country,encap_mode,isp_profile,is_atm,vpi,vci,t_isup,t_type,proto,ipaddr,netmask,gateway,hostname,flowcontrol,negotiation_mode,username,password,t_dialtype,t_linktype,t_timeobj,lcpechointerval,lcpechofailure,service,mtu,mru,mss_clamping_type,mss_clamping_value,dns1,dns2,uplink,downlink,authserver,authdomain,vlanTag,vlanid,qosTag,unicast,auto,url,option28,option50,option51,option55,option60,option61_type,option61 **/** id,enable,ip | `load;add` |
| `macFiltering.html` | enable,filter_mode,interfaces **/** name,mac | `prompt\|add\|delete` |
| `mdns.html` | switch,forward_rules **/** description,server_network,client_network,service,id **/** description,server_network,client_network,service **/** name,domain,type | `add\|delete` |
| `nat_dmz.html` | name,interface,wan_ip,ipaddr,enable **/** name,interface,wan_ip,ipaddr,enable,t_label | `prompt\|add\|delete` |
| `noipddns.html` | interface,name,passwd,interval,enable,connState,domain,t_label **/** interface,name,passwd,domain,interval,enable | `prompt\|add\|delete` |
| `one_nat.html` | name,interface,internal_ip,external_ip,dmz,enable,comment **/** name,internal_ip,interface,external_ip,dmz,enable,comment,t_label | `prompt\|add\|delete` |
| `online.html` | interface,mode,gateway,dns,enable,state,t_label | `prompt` |
| `openvpn_client.html` | username,password **/** certFile **/** name,mode,username,password,enabled,proto,port,remote_server,local_network,wan,cid | `upload;prompt\|add\|delete` |
| `openvpn_server.html` | name,enabled,full_mode,account_pwd,proto,port,local_network,wan,ippool,ldap_profile,ippool,dns1,dns2,authtype,cid **/** name,enabled,full_mode,account_pwd,proto,port,local_network,wan,ippool,dns1,dns2,authtype,ldap_profile,ippool,cid | `prompt\|add\|delete;generate` |
| `openvpn_tunnel.html` | name,bindif,localIp,remoteIp,upbytes,downbytes,uptime | - |
| `ospf.html` | status,auto,router_id **/** originate,always,metric,metric_type **/** distance,rfc_compatible,spf_delay,spf_hold_init,spf_hold_max,max_path,passive_def **/** ip,wildcard_mask,area_id **/** interface,ip_mask,working,priority,retransmit,hello,dead,transmit,cost,network_type,passive,mtu_ignore,auto_type,simple_key,md5_key_id,md5_key,state,dr,bdr **/** interface,ip_mask,priority,retransmit,hello,dead,transmit,cost,network_type,passive,mtu_ignore,auto_type,simple_key,md5_key_id,md5_key,state,dr,bdr **/** interface,neighbor_ip,router_id,area_id,option,priority,dead,event,retrans_quelen,dead1 **/** router_id,area_id,lsa_type,link_id,age,seq,chk_sum,option | `add\|delete` |
| `phddns.html` | interface,name,passwd,interval,enable,connState,userType,domain,t_label **/** interface,name,passwd,interval,enable | `prompt\|add\|delete` |
| `policy_routing.html` | name,service_type,src_ipgroup,dst_ipgroup,interfaces,timeobj,mode,comment,state,index,src,dst,dst_country_group,dst_domain,flag **/** name,service_type,src_ipgroup,dst_ipgroup,interfaces,timeobj,mode,comment,state,index,t_label,src,dst,dst_country_group,dst_domain,flag | `prompt\|add\|delete` |
| `port_trigger.html` | interface,wan_ip,name,trigger_port,trigger_protocol,external_port,external_protocol,enable,t_label **/** interface,wan_ip,name,trigger_port,trigger_protocol,external_port,external_protocol,enable | `prompt\|add\|delete` |
| `pptp_client.html` | tunnelname,username,password,pns,outif,mppeencryption,workmode,remotesubnet,uplink,downlink,enable,balance **/** tunnelname,username,password,pns,outif,workmode,mppeencryption,remotesubnet,uplink,downlink,enable,balance,t_outif_label | `prompt\|add\|delete` |
| `pptp_global.html` | lcpechointerval,pptphellointerval,netbios_passthrough,vpn_to_internet | - |
| `pptp_server.html` | bindif,authtype,mppeencryption,ldap_profile,ippool,ms_dns1,ms_dns2,netmode,maxsessions,remotesubnet,networktype,custom_network,local_network,enable **/** bindif,authtype,mppeencryption,ldap_profile,ippool,ms_dns1,ms_dns2,netmode,maxsessions,remotesubnet,networktype,custom_network,local_network,enable,t_label | `prompt\|add\|delete` |
| `pptp_tunnel.html` | isserver,username,ifname,localpppip,remoteip,remotepppip,dns | `prompt\|refresh` |
| `qos.html` | qos_enable,threshold_enable,qos_threshold **/** name,if_ping,if_pong,source_type,network,ip_group,rate_max,rate_max_mate,mode,time,comment,position,enable,ip_type,t_ping_label,t_pong_label **/** name,if_ping,if_pong,source_type,network,ip_group,rate_max,rate_max_mate,mode,time,comment,position,enable,ip_type | `prompt\|add\|delete` |
| `qos_Band_ctrl.html` | name,status,direction,inbound,outbound,class1,class2,class3,others,udpEnable,udp,ack,wan_status **/** name,status,direction,inbound,outbound,class1,class2,class3,others,udpEnable,udp,ack **/** class,direction,ratio,inbound,outbound | - |
| `qos_Class_role.html` | class,ip,status,src_ip,dst_ip,dscp,service,rule,ipt_order,id | `prompt\|add\|delete` |
| `qos_VoIP.html` | status,port | - |
| `quick_setup.html` | pin_code,puk_code,new_pin_code **/** profile_id,profile_name,pdp_type,apn_type,apn,username,password,authentication_type **/** dhcp_mode,relay_server_ipaddr,ipaddr,netmask,ipaddr_start,ipaddr_end **/** setisp,locindex,ispindex,dial_num,apn,username,password,dial_num_hidden,apn_hidden,username_hidden,password_hidden **/** proto,ipaddr,netmask,gateway,dns1,dns2,username,password,server,auto,url | `read;load;update;write` |
| `reboot_schedule.html` | id,name,status,next_execute,timing_type,day_of_month,day_of_week,hour,minute **/** id,name,status,timing_type,day_of_month,day_of_week,hour,minute | `prompt\|add\|delete` |
| `remote_mngt.html` | ipaddr,enabled **/** ipaddr,enabled,edit | `prompt\|add\|delete` |
| `rip_routing.html` | enable **/** rip_version,rip_distance,auto_summary,update_timer,timeout_timer,garbage_timer,max_path **/** ipaddress,mask **/** interface,ipaddress,status,send_version,receive_version,split_horizon_mode,authen_mode,key,key_id,password **/** send_version,receive_version,split_horizon_mode,authen_mode,key,key_id | `add\|delete` |
| `rules.html` | id,name,schedule,qos,qos_class,schedule,app_id **/** id,name,category | `add\|delete` |
| `service.html` | name,proto,sport,dport,type,code,comment,flag,ref **/** name,proto,sport,dport,type,code,comment | `prompt\|add\|delete` |
| `session_limits.html` | status **/** name,ipgroup,max_conn,status | `prompt\|add\|delete` |
| `session_monitor.html` | ipgroup,ipaddr,max_connects,current_connects | - |
| `sessmngr.html` | authtype,ip,username,uptime,mac | - |
| `snmp.html` | snmp_v1_v2_en,sys_contact,sys_name,sys_location,get_community,get_source,snmp_v3_en,username,password | - |
| `static_routing.html` | name,target,netmask,gateway,interface,metric,note,reachability,enable,t_label **/** name,target,netmask,gateway,interface,metric,note,reachability,enable | `prompt\|add\|delete` |
| `system_log.html` | key,time,type,level,content | `save` |
| `system_routetbl.html` | dest,mask,gateway,interface,metric,t_label | - |
| `system_state.html` | ifname,isp_name,network_type,band,data,upload_speed,download_speed,sim_status,signal_strength,rsrp,rsrq,snr,imei **/** t_label,t_proto,t_isup,ip_passthrough_status,ipaddr,netmask,macaddr,gateway,dns1 **/** t_label,conntype,isup,ip6addr,ip6gw,pri_dns | - |
| `time_mngt.html` | weekdays,fromHour,fromMin,toHour,toMin,addTime,time1,time2,time3,time4,time5,time6,time7,time8,time9,time10,time11,time12 **/** slots **/** entry_name,time_mode,slots,note | `prompt\|add\|delete` |
| `time_setting.html` | timezone,ntp_svr1,ntp_svr2 **/** date,time **/** type,timezone,date,time,lte_block_ntp,ntp_svr1,ntp_svr2,gmt_status **/** dstStatus,dstMode,modeCountry,recurringTimeOffset,startCount,startWeekday,startMonth,startHour,startMin,endCount,endWeekday,endMonth,endHour,endMin,dateTimeOffset,startDateMonth,startDateDay,startDateHour,startDateMin,endDateMonth,endDateDay,endDateHour,endDateMin | `gmt;get_sys_time` |
| `upnp.html` | server_iface,external_iface,state **/** serviceName,protocal,interface,internalClient,externalPort,internalPort,enable,t_label **/** serviceName,protocal,interface,internalClient,externalPort,internalPort,enable | - |
| `url_filtering.html` | enable,safe_search_enable,block_page_enable,block_message **/** file **/** usergroupname,action,filter_way,filter_content,action1,redirect,time,comment,enable,mode,content_filter_type,content_filter | `upload;prompt\|add\|delete` |
| `usbModem.html` | locindex,ispindex,setisp,pincode,dial_num,apn,username,password,dial_num_hidden,apn_hidden,username_hidden,password_hidden,connectmode,uplink,downlink,authentype,pdp_type,mtu,manualdns,primarydns,seconddns,connectmode,maxidletime,option28,option50,option51,option55,option60,option61_type,option61 | `connect;disconnect` |
| `usb_backup.html` | enable,config,log,timing_type,day_of_month,day_of_week,month_of_year,hour,minute,max_num_of_files,retention,path,uuid,invalid_path **/** filename,backup_time,size | `generate` |
| `usb_firmware_upgrade.html` | path,firmware_version,hardware_version | - |
| `usb_storage.html` | deviceName,volumn,total,used,available,serial,uuid **/** config,log **/** path | `scan;refresh` |
| `usermngr_backup.html` | archive | `backup;loadcfg` |
| `usermngr_user.html` | userType,userName,password,expireTime,validPeriod,macBindType,macBindAddr,maxUser,upBand,downBand,noteName,noteTel,noteNote,enable | `prompt\|add\|delete` |
| `virtual_server.html` | name,interface,wan_ip,external_port,internal_port,ipaddr,protocol,enable,t_label **/** name,interface,wan_ip,external_port,internal_port,ipaddr,protocol,enable | `prompt\|add\|delete` |
| `vlan_vlanSetting.html` | vlan,name,ports,desc,users **/** vlan,name,desc | `prompt\|add\|delete` |
| `vpn_peers.html` | interface,status,public_key,endpoint,endpoint_port,allowed_address,preshared_key,alive_time,tx,rx,last_handshake,comment,tx_packet,rx_packet **/** interface,public_key,endpoint,endpoint_port,allowed_address,preshared_key,alive_time,comment,status | `prompt\|add\|delete` |
| `vpn_user.html` | localip,ippool,ms_dns1,ms_dns2,netmode,maxsessions,remotesubnet,networktype **/** server **/** username,password,type,localip,ippool,ms_dns1,ms_dns2,netmode,maxsessions,remotesubnet,networktype,server | `prompt\|add\|delete` |
| `vpn_wireguard.html` | id,name,status,mtu,tx,rx,tx_packet,rx_packet,listen_port,private_key,public_key,local_ipaddr | `prompt\|add\|delete;generate` |
| `web_filter.html` | enable **/** rulename,group,rule_type,website,action,redirect,time,comment,state,position | `prompt\|add\|delete` |
| `web_group.html` | imageFile **/** name,textname,members,refer,config,comment | `upload;prompt\|add\|delete` |
| `web_security.html` | state **/** addr,websubmit,fileext,timeobj,comment,state | `prompt\|add\|delete` |
| `wportal.html` | imageFile **/** enable,wired_auth,auto_disconnect,auth_port,wportal_page_type,page_title,wel_info,background,copyright,external_url,external_url_succ,external_url_fail,wportal_type,remind_enable,remind_time,remind_type,remind_interval,remind_page_title,remind_page_content,first_server_ip,second_server_ip,portal_port,share_key,send_count,expire_time,auth_type,free_interval,interface,ldap_profile,https_redirect | `upload` |
| `wportal_free.html` | name,strategy_type,url,src_ipset,dst_ipset,mac,sport,dport,service_type,zone,comment,enable,t_label **/** name,strategy_type,url,src_ipset,dst_ipset,mac,sport,dport,service_type,zone,comment,enable | `prompt\|add\|delete` |

## Додаток C. Свідомо не викликались

Дії, експорт секретів, активні сканування або функції, яких ER605 не має (Wi-Fi, LTE):

- `arp_defense?form=arp_scan`
- `arp_defense?form=arp_scan_result`
- `arplist?form=reachable`
- `auto_backup?form=export`
- `auto_backup?form=files`
- `auto_backup?form=restore`
- `auto_backup?form=upgrade_via_usb`
- `controllerSettings?form=informUrl`
- `customddns?form=update_url`
- `dhcps?form=reservation_export`
- `dhcps?form=reservation_upload`
- `diagnose?form=log`
- `diagnostic?form=diag`
- `disk_setting?form=scan`
- `dnsproxy_security?form=dnssec_diagnose`
- `firmware?form=config`
- `folder_sharing?form=backup`
- `folder_sharing?form=restore`
- `global_ldap?form=cert_standalone`
- `global_ldap?form=global_ldap_tree`
- `interface_wan?form=connect`
- `interface_wan?form=disconnect`
- `ipmac_import?form=bind_list`
- `ipmac_import?form=multi_bind_list`
- `isp?form=isp_upgrade`
- `ldap?form=ldap_tree`
- `logical_wan?form=connect`
- `logical_wan?form=disconnect`
- `network_mobile?form=cellular_data`
- `network_mobile?form=cellular_status`
- `network_mobile?form=isp_profile_list`
- `network_mobile?form=pin`
- `network_mobile?form=puk`
- `network_mobile?form=setting`
- `openvpn?form=cert_standalone`
- `rip?form=config`
- `sslvpnserver_global?form=sslvpn_server_config`
- `system?form=logout`
- `usermngr?form=config`
- `wireguard?form=private_key`
- `wireless?form=basic`
- `wireless?form=ssids`
- `wireless?form=vlan`
- `wlan_state?form=status`
