<div align="center">

<img src="assets/golem.webp" alt="Logo GOLEM" width="220">

# Golem pro Android

**Tvůj Golem v kapse. Pracuje doma na počítači, ty ho řídíš odkudkoliv.**

[![CI](https://github.com/MindForgeSynaptix/Golem-Android/actions/workflows/ci.yml/badge.svg)](https://github.com/MindForgeSynaptix/Golem-Android/actions/workflows/ci.yml)
[![Stáhnout](https://img.shields.io/github/v/release/MindForgeSynaptix/Golem-Android?label=st%C3%A1hnout)](https://github.com/MindForgeSynaptix/Golem-Android/releases/latest)
[![Licence](https://img.shields.io/badge/licence-Apache--2.0-blue.svg)](LICENSE)
![Platforma](https://img.shields.io/badge/platforma-Android%2010%2B-3DDC84.svg)
![Spojení](https://img.shields.io/badge/spojení-TLS%201.3-62B0FF.svg)

[Funkce](#funkce) · [Instalace](#instalace) · [Párování](#spárování-s-počítačem) · [Mimo domov](#mimo-domov) · [Bezpečnost](#bezpečnost) · [Vývoj](#vývoj) · [English](#english)

</div>

---

Aplikace na dálku ovládá [Golema](https://github.com/MindForgeSynaptix/Golem), autonomního AI agenta, který běží na tvém počítači.
Vidíš, co právě píše a dělá, odpovídáš mu, schvaluješ jeho kroky a dostáváš oznámení. Spojení jde přímo mezi telefonem a počítačem,
bez účtu a bez cizího serveru.

## Funkce

| Oblast | Co aplikace umí |
|---|---|
| **Chaty** | Chaty ze všech projektů, hledání, nový chat, přejmenování a archivace. |
| **Živý průběh** | Text, přemýšlení, kroky nástrojů i čtení zadání, také u práce spuštěné na počítači. |
| **Schvalování** | Příkaz nebo úpravu povolíš jednou, v celém chatu, nebo zamítneš. |
| **Řízení** | Zastavení, režim, model a osobnost. Ke zprávě jde přiložit obrázek. |
| **Oznámení** | Telefon dá vědět, když Golem skončí nebo čeká na povolení, i se zavřenou aplikací. |
| **Spolehlivost** | Po výpadku nebo restartu Golema se připojí sama a rozepsaná zpráva zůstane. |
| **Soukromí** | Žádný účet, reklamy ani sledování. Chaty se do telefonu neukládají. [Zásady](PRIVACY.md) |

Nastavení Golema, účty, moduly, zálohy a paměť se z telefonu záměrně měnit nedají.

## Požadavky

| | |
|---|---|
| Telefon | Android 10 nebo novější |
| Počítač | [Golem 1.4.0](https://github.com/MindForgeSynaptix/Golem/releases/latest) nebo novější, zapnutý a spuštěný |
| Síť | stejná Wi-Fi, mimo domov vlastní VPN |

## Instalace

1. V telefonu **[stáhni aplikaci](https://github.com/MindForgeSynaptix/Golem-Android/releases/latest)** (soubor `Golem-Android-<verze>.apk`, 0,5 MB) a otevři ji.
2. Android se zeptá, jestli prohlížeč smí instalovat neznámé aplikace. Povol to a po instalaci to zase vypni.

V Google Play aplikace zatím není. Novější verzi nainstaluješ stejně, párování zůstane.

## Spárování s počítačem

1. V Golemovi na počítači otevři **Nastavení, Aplikace v telefonu** a zapni **Povolit připojení telefonu**.
2. Windows se zeptají, jestli Golema pustit do sítě. Povol jen **privátní sítě**.
3. Připoj telefon na stejnou Wi-Fi, otevři aplikaci, klepni na **Naskenovat kód** a namiř na obrazovku.

Kód platí 10 minut a jen jednou. Nikomu ho neposílej.

<details>
<summary><b>Telefon se nepřipojí</b></summary>

- Domácí Wi-Fi musí být ve Windows nastavená jako privátní (Nastavení, Síť a internet, vlastnosti Wi-Fi).
- Telefon nesmí být na síti pro hosty.
- Když se okno brány firewall neukázalo, přidej `golem-daemon.exe` ručně: Zabezpečení Windows, Brána firewall, Povolit aplikaci.
  Nebo spusť v PowerShellu jako správce:

```powershell
New-NetFirewallRule -DisplayName "Golem v telefonu" -Direction Inbound -Protocol TCP -LocalPort 7710 -Profile Private -Action Allow
```

</details>

## Mimo domov

Telefon a počítač potřebují společnou soukromou síť. Nejjednodušší je [Tailscale](https://tailscale.com/download): pro osobní použití je
zdarma, chce vlastní účet a program na obou zařízeních.

1. Nainstaluj Tailscale na počítač i do telefonu a na obou se přihlas pod stejným účtem.
2. V Golemovi se u **Připojení mimo domov** ukáže „připravené“. Telefon spárovaný dřív dostane novou adresu, až se jednou připojí doma.
3. Mimo domov zapni v telefonu Tailscale a otevři Golema.

Když pravidlo firewallu platí jen pro privátní sítě a přes Tailscale se telefon nepřipojí, nastav síť Tailscale ve Windows také jako
privátní. S vlastní VPN (WireGuard, router) přidej adresu počítače v aplikaci: Nastavení telefonu, Přidat jinou adresu počítače.

**Port na routeru do internetu neotvírej.** Není potřeba a Golem spojení z veřejných adres odmítá.

## Oznámení a baterie

Aplikace drží na pozadí spojení s počítačem a má kvůli tomu tiché trvalé oznámení. Vypneš to v Nastavení telefonu, Hlídat Golema na
pozadí. Po restartu telefonu aplikaci jednou otevři. Někteří výrobci aplikace na pozadí ukončují; v nastavení baterie pak Golemovi
povol neomezený provoz.

## Bezpečnost

Kdo ovládá Golema, může na počítači spouštět příkazy. Proto má telefon vlastní spojení s vlastními pravidly:

- **Vypnuté, dokud ho nezapneš.** Potom Golem přijímá jen adresy z místní sítě a soukromé VPN.
- **TLS 1.3 a otisk certifikátu.** Telefon ho zná z QR kódu, takže se za tvůj počítač nikdo nevydá.
- **Vlastní klíč každého telefonu.** Vzniká v zabezpečeném úložišti Androidu a nejde z něj vytáhnout.
- **Jen potřebné příkazy.** Nastavení, účty, klíče ani párování dalších telefonů z telefonu nejdou.

**Ztracený telefon:** na počítači Nastavení, Aplikace v telefonu, **Odebrat přístup**. Telefon se hned odpojí a jeho klíč přestane platit.
Do té doby ho chrání jen zámek obrazovky, proto si ho nastav.

Podrobnosti: [bezpečnostní model](https://github.com/MindForgeSynaptix/Golem/blob/main/docs/11_BEZPECNOST.md) ·
[protokol](https://github.com/MindForgeSynaptix/Golem/blob/main/docs/13_DATA_A_API.md) ·
[proč zrovna takhle (ADR-022)](https://github.com/MindForgeSynaptix/Golem/blob/main/docs/ADR.md)

## Stav projektu

Aplikace je funkční. Známá omezení:

- Zkoušená je v emulátoru s Androidem 16. Na skutečných telefonech, s delším provozem na pozadí a přes Tailscale zatím ne.
- Hlas a panely Procesy a Změny v telefonu nejsou.
- Obrázky a zvuky, které Golem vytvořil, se otevřou jen na počítači.
- Verze pro iPhone není.

## Architektura

```
        telefon                                   počítač
 ┌──────────────────────┐               ┌──────────────────────────┐
 │ stránka (React)      │               │ golem-daemon             │
 │   │ most             │   TLS 1.3     │   spárované telefony     │
 │ nativní část (Java) ─┼── port 7710 ──┼─► povolené příkazy       │
 │   klíč, oznámení     │  Wi-Fi / VPN  │   agent, modely, projekty│
 └──────────────────────┘               └──────────────────────────┘
```

Obrazovky chatu sdílí aplikace s oknem na počítači, proto jejich zdroj leží v Golemovi a tady je připnutý jako submodul.

| Složka | Obsah |
|---|---|
| `java/` | spojení (`Link`), klíč a párování (`Pairing`), oznámení (`App`), hlídání na pozadí (`LinkService`), okno (`MainActivity`) |
| `res/` | ikona, texty a pravidla sítě |
| `golem/` | submodul Golema, stránka je v `golem/apps/desktop/src/mobile` |
| `scripts/build.py` | stažení nástrojů, sestavení, podpis a emulátor |

## Vývoj

Sestavuje se bez Gradlu a Android Studia. Potřebuješ Windows, Python 3.11 nebo novější a Node.js 22 nebo novější.

```powershell
git clone --recurse-submodules https://github.com/MindForgeSynaptix/Golem-Android.git
cd Golem-Android
python scripts\build.py --setup   # jednou: JDK a nástroje Android SDK, 322 MB, před stažením se zeptá
python scripts\build.py           # build\Golem-Android-<verze>.apk
```

Při prvním sestavení vznikne podpisový klíč v `~/.golem-android/key`. Do repozitáře nepatří, zálohuj si ho a nikomu nedávej.

- **Zkoušení přes USB, bez Wi-Fi a firewallu:** `python scripts\build.py --debug --install`, potom
  `adb reverse tcp:7710 tcp:7710` a v nastavení Golema `[phone] host = "127.0.0.1"`, `addresses = ["127.0.0.1"]`.
- **Emulátor:** `--setup --emulator` ho stáhne (1,3 GB), `--emulator` spustí. Potřebuje součást Windows „Platforma hypervisoru
  systému Windows“.
- **Stránka v prohlížeči:** ve složce `golem\apps\desktop` `npm run dev` a http://127.0.0.1:1420/mobile.html.

GitHub při každé změně větve `main` sestaví zkušební APK s jednorázovým klíčem.

## English

Golem for Android is a remote control for [Golem](https://github.com/MindForgeSynaptix/Golem), an autonomous AI agent that runs on your own
Windows computer. Follow its work live, send messages, approve or deny its steps, switch the mode, model and persona, and get a
notification when it finishes or needs you. The phone talks directly to your computer over TLS 1.3, with no account and no server in between.

1. Install [Golem 1.4.0 or newer](https://github.com/MindForgeSynaptix/Golem/releases/latest) on the computer and the APK from the
   [latest release](https://github.com/MindForgeSynaptix/Golem-Android/releases/latest) on the phone (Android 10+).
2. In Golem open **Settings, Phone app**, turn on **Allow the phone to connect** and scan the code. Allow Golem on private networks only.
3. Away from home, use a private VPN such as Tailscale. Never forward the port on your router.

The app follows the language set in Golem (Czech or English). It has been tested in an Android 16 emulator, not yet on real phones.
See the [privacy policy](PRIVACY.md).

## Licence

Golem pro Android je dostupný pod licencí [Apache 2.0](LICENSE), viz také [NOTICE](NOTICE). Použité knihovny a jejich licence ukazuje aplikace
v Nastavení telefonu, Použité knihovny.
