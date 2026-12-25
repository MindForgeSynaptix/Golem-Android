# Zásady ochrany soukromí

Platí pro aplikaci Golem pro Android (`cz.golem.phone`). Poslední změna: 25. prosince 2026.

**Aplikace nesbírá žádné údaje.** Nemá účty, reklamy, analytiku ani vlastní server. Vývojář se nedozví, že ji používáš.

- **S kým komunikuje:** jen s Golemem na tvém počítači, se kterým telefon spáruješ. Spojení je šifrované (TLS 1.3) a jde přes tvoji
  síť nebo tvoji VPN. Odkaz z chatu se otevře v prohlížeči, až na něj klepneš.
- **Co ukládá v telefonu:** adresy a název počítače, otisk jeho certifikátu, identifikátor telefonu, svoje nastavení a soukromý klíč
  v zabezpečeném úložišti Androidu, ze kterého nejde vytáhnout. Chaty se do telefonu neukládají, načítají se z počítače.
- **Co posílá do počítače:** tvoje zprávy, vybrané obrázky, příkazy pro Golema a při párování výrobce a model telefonu, abys ho
  v seznamu poznal.
- **Co s tím udělá Golem:** běží na tvém počítači. Když si v něm sám připojíš cloudový model (Claude nebo OpenAI), posílá zprávy jeho
  poskytovateli podle jeho podmínek.

**Oprávnění**

| Oprávnění | K čemu |
|---|---|
| Kamera | čtení QR kódu při párování; obraz se zpracuje v telefonu a nikam se neukládá ani neposílá |
| Oznámení | zpráva, že Golem skončil nebo čeká na povolení |
| Síť a služba na popředí | spojení s počítačem, i když aplikace není na obrazovce |

**Smazání:** *Nastavení telefonu, Odpojit telefon od počítače* nebo odinstalování smaže z telefonu všechno. Na počítači telefon odebereš
v *Nastavení, Aplikace v telefonu*.

Dotazy: [založ issue](https://github.com/MindForgeSynaptix/Golem-Android/issues). Nepiš do něj nic soukromého, je veřejné.

---

# Privacy policy

Applies to the Golem app for Android (`cz.golem.phone`). Last updated: 25 December 2026.

**The app collects no data.** It has no accounts, ads, analytics or server of its own. The developer never learns that you use it.

- **Who it talks to:** only Golem on your own computer, the one you pair the phone with. The connection is encrypted (TLS 1.3) and runs over
  your network or your VPN. A link in a chat opens in your browser only when you tap it.
- **What it stores on the phone:** the computer's addresses and name, its certificate fingerprint, a device identifier, app settings and a
  private key in the Android Keystore, which can't be extracted. Chats aren't stored on the phone, they are loaded from the computer.
- **What it sends to the computer:** your messages, the images you pick, commands for Golem and, when pairing, the phone's manufacturer and
  model so that you can recognise it in the list.
- **What Golem does with it:** Golem runs on your computer. If you connect a cloud model (Claude or OpenAI) yourself, it sends messages to
  that provider under the provider's terms.

**Permissions:** the camera reads the pairing QR code on the device, and the picture is never stored or sent. Notifications tell you that Golem has
finished or needs an approval. Network access and the foreground service keep the connection to your computer.

**Deletion:** *Phone settings, Disconnect the phone from the computer*, or uninstalling the app, removes everything from the phone. On the computer,
remove the phone in *Settings, Phone app*.

Questions: [open an issue](https://github.com/MindForgeSynaptix/Golem-Android/issues). Issues are public, so don't include anything private.
