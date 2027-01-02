# StradaOS-W204

**Srpski** · [English](README.en.md)

Izmenjena verzija launchera [StradaOS](https://github.com/lordnordic-debug/StradaOS) za Android jedinicu u Mercedesu W204. Mapa je preko celog ekrana, a auto, klima, vrata, kilometri i telefon su u istom prikazu, na srpskom.

<img src="../docs/w204/sr/pocetni.webp" alt="Početni ekran: mapa preko celog ekrana, 3D auto, brzina, znak za ograničenje, kilometri i muzika" width="100%">

> [!NOTE]
> Ovo **nije zvanični StradaOS**. Original pravi [lordnordic-debug](https://github.com/lordnordic-debug/StradaOS) sa saradnicima i za svaki drugi ekran treba uzeti njihovu verziju sa [stradaos.org](https://stradaos.org/). Ovde su izmene za jedan auto, rađene od novembra 2026. na osnovi originala **2.63.0**.

## Pre i posle

Isti ekran (1280×480), isto mesto na mapi i ista pesma.

| Original 2.63.0 | Ova verzija |
|---|---|
| <img src="../docs/w204/original.webp" alt="Početni ekran originala: kartica vozila, mapa u sredini i traka sa aplikacijama"> | <img src="../docs/w204/sr/pocetni.webp" alt="Početni ekran ove verzije: mapa preko celog ekrana"> |

Ceo spisak promena u kodu: [poređenje sa originalom 2.63.0](https://github.com/marinkovicPavle/StradaOS-W204/compare/9a87d2a3223c91c01153055e43c95c05a01a9613...main).

## Šta je promenjeno

<table>
<tr>
<td width="50%"><img src="../docs/w204/sr/voznja.webp" alt="Početni ekran u vožnji"></td>
<td width="50%"><b>Mapa preko celog ekrana</b><br>Kad auto krene, kartica sa 3D modelom se skloni i ostaje mapa. Dole levo su brzina, ograničenje na tom putu, današnji kilometri i koliko je ostalo do zamene ulja.</td>
</tr>
<tr>
<td><b>Dnevna tema</b><br>Svetla ili tamna tema može da prati svetla auta. Noću i 3D model ima upaljene farove, a okreće se prevlačenjem prsta.</td>
<td><img src="../docs/w204/sr/pocetni-dan.webp" alt="Početni ekran danju"></td>
</tr>
<tr>
<td><img src="../docs/w204/sr/vrata.webp" alt="Crveno obaveštenje: prednja leva vrata otvorena u vožnji"></td>
<td><b>Otvorena vrata</b><br>Malo obaveštenje pri vrhu, umesto fabričkog koje prekrije ceo ekran. U mestu je narandžasto, u vožnji crveno.</td>
</tr>
<tr>
<td><b>Klima</b><br>Traka pri dnu se pojavi kad nešto promeniš na klimi i istakne baš to. Samo prikazuje, klimom se i dalje upravlja dugmadima u autu.</td>
<td><img src="../docs/w204/sr/klima.webp" alt="Traka klime sa istaknutom temperaturom"></td>
</tr>
<tr>
<td><img src="../docs/w204/sr/kilometri.webp" alt="Kilometri danas, od paljenja i po danima"></td>
<td><b>Kilometri</b><br>Od paljenja, danas i poslednjih 7 dana. Računaju se iz kilometraže samog auta, pa se broji i ono što pređeš dok je otvoren CarPlay.</td>
</tr>
<tr>
<td><b>Brzi prekidači</b><br>Dodir na Wi-Fi i Bluetooth gore otvara prozor sa prekidačima i osvetljenjem. Pločice biraš sam.</td>
<td><img src="../docs/w204/sr/prekidaci.webp" alt="Prozor sa brzim prekidačima"></td>
</tr>
<tr>
<td><img src="../docs/w204/sr/aplikacije.webp" alt="Prozor sa aplikacijama"></td>
<td><b>Aplikacije i CarPlay</b><br>Umesto donje trake, aplikacije su u prozoru. CarPlay i Android Auto su jedna kartica, na kojoj se vidi da li je telefon povezan.</td>
</tr>
<tr>
<td><b>COMAND točkić</b><br>Svako dugme može da se izabere okretanjem i pritiskom, a okvir pokazuje gde si. „Nauči točkić” zapamti koje tastere šalje tvoj točkić.</td>
<td><img src="../docs/w204/sr/tockic.webp" alt="Plavi okvir oko dugmeta za sledeću pesmu"></td>
</tr>
</table>

### Ono što se ne vidi na slikama

| Izmena | Šta radi | Kod |
|---|---|---|
| Bez pitanja koji launcher | Jedinica više ne pita pri paljenju šta da otvori, a StradaOS se sam pojavi | [`NoAsk`](../app/src/main/java/com/stradaos/launcher/NoAsk.java), [`HomeWatch`](../app/src/main/java/com/stradaos/launcher/HomeWatch.java) |
| Pesma sa telefona | Naslov i dugmad rade preko fabričkog Bluetooth-a, a zvuk pređe na telefon bez otvaranja fabričke aplikacije | [`Wwc2Bt`](../app/src/main/java/com/stradaos/launcher/Wwc2Bt.java), [`Wwc2Sound`](../app/src/main/java/com/stradaos/launcher/Wwc2Sound.java) |
| Signal i baterija telefona | Crtice pored Bluetooth ikone; traži root | [`PhoneLevel`](../app/src/main/java/com/stradaos/launcher/PhoneLevel.java) |
| Spoljna temperatura | Sa senzora auta, u gornjoj traci | [`Wwc2`](../app/src/main/java/com/stradaos/launcher/Wwc2.java) |
| Oštrija mapa | Crta se u punoj rezoluciji i okreće u smeru vožnje | [`LiveMapView`](../app/src/main/java/com/stradaos/launcher/LiveMapView.java), [`Follow`](../app/src/main/java/com/stradaos/launcher/Follow.java) |
| Manje posla za slab procesor | Mapa miruje dok auto stoji: na emulatoru 0,3 % procesora umesto 9,3 %. Na jedinici nije mereno | [`Lite`](../app/src/main/java/com/stradaos/launcher/Lite.java), [`NextFrame`](../app/src/main/java/com/stradaos/launcher/NextFrame.java), [`Aot`](../app/src/main/java/com/stradaos/launcher/Aot.java) |
| Ispravan datum | GPS nekih jedinica vraća datum 19,6 godina unazad; prikaz i kilometri koriste ispravljen | [`Clock`](../app/src/main/java/com/stradaos/launcher/Clock.java) |
| Ugasi ekran | Crn ekran na dugme, muzika svira dalje | [`Main`](../app/src/main/java/com/stradaos/launcher/Main.java) |
| Ikone fabričkih aplikacija | Nacrtane u stilu StradaOS-a | [`FactoryIcons`](../app/src/main/java/com/stradaos/launcher/FactoryIcons.java) |
| Srpski jezik | Ceo interfejs, latinica i ćirilica | [`sr.txt`](../app/src/main/assets/i18n/sr.txt), [`sr-Cyrl.txt`](../app/src/main/assets/i18n/sr-Cyrl.txt) |

### Šta je iz originala

Sve ostalo: navigacija i mape bez interneta, teme, OBD-II, StradaOS Link, podsetnici za održavanje, rezervna kopija i ostalih 14 jezika. Opis je u [README-u originala](../README.en.md) (na engleskom). Slanje izveštaja autorima originala je ovde ugašeno, da im ne stižu greške iz ove verzije. Podaci i dozvole su opisani u [PRIVACY.md](../PRIVACY.md) (na španskom).

## Za koju jedinicu

| Auto | Mercedes W204 |
|---|---|
| Fabrički sistem jedinice | wwc2 (aplikacije `com.wwc2.*`) |
| Android | 8.1 |
| Procesor i memorija | MediaTek MT6580, 1 GB RAM |
| Ekran | 1280×480 |

Vrata, klima, kilometri, spoljna temperatura i pesma sa telefona rade samo na wwc2 jedinicama. Mapa preko celog ekrana, 3D auto, točkić i srpski ne zavise od toga, ali su probani samo na ovoj.

**Provereno u kolima (1. januar 2027):** verzija na osnovi 2.59 sa novim početnim ekranom. Osnova 2.63, znak za ograničenje i poslednja ispravka točkića za sada su provereni samo testovima na računaru.

## Instalacija

Gotov APK u [izdanjima](https://github.com/marinkovicPavle/StradaOS-W204/releases) je od 23. decembra 2026. i **nema novi početni ekran**. Za ono što je na slikama napravi svoj APK. Treba ti JDK 17 i Android SDK 35:

```bash
git clone https://github.com/marinkovicPavle/StradaOS-W204.git
cd StradaOS-W204
./gradlew assembleDebug
```

APK je u `app/build/outputs/apk/debug/`. Instalira se pod imenom „StradaOS Prueba”, pored originala ako ga već imaš.

Posle prvog pokretanja:

1. **Podešavanja → Sistem → Jezik**: Srpski ili Српски.
2. **Podešavanja → Tvoje vozilo → Jedinica**: uključi obaveštenje o vratima i traku klime. Android traži dozvolu „Prikaz preko drugih aplikacija”.
3. **Podešavanja → Sistem**: „Nauči točkić”, i „Bez pitanja koji launcher” ako jedinica pita pri svakom paljenju.

Aplikacija i dalje javlja kad izađe nova verzija originala. Ova verzija se ne ažurira tim putem.

## Grane

| Grana | Sadržaj |
|---|---|
| [`main`](https://github.com/marinkovicPavle/StradaOS-W204/tree/main) | ova verzija |
| [`original`](https://github.com/marinkovicPavle/StradaOS-W204/tree/original) | čist original 2.55.1, od kog je spajanje počelo |

## Licenca i zasluge

[GNU GPL v3.0](../LICENSE), ista kao original.

- **StradaOS**: [lordnordic-debug](https://github.com/lordnordic-debug/StradaOS) i saradnici. Njihove zasluge za mape, vreme i biblioteke su u [README-u originala](../README.en.md).
- **3D auto**: „Mercedes-Benz W204 2007-2014”, autor [Mercedesiarz_2025](https://sketchfab.com/szymonpasterczyk), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). Izmenjene su felne, značka i materijali.
- **Ideje i deo koda** za paljenje, svetla i 3D auto: [LiteDash](https://github.com/IrvingGuerra/litedash) (GPL-3.0).
- **Nazivi wwc2 signala**: [NetworksService2](https://github.com/Vampaire27/NetworksService2). Kod nije preuzet.
- **Mapa na slikama**: pojednostavljen crtež centra Beograda od podataka © [OpenStreetMap saradnika](https://www.openstreetmap.org/copyright).

Slike su napravljene od stvarnih ekrana aplikacije, na računaru, sa izmišljenim podacima (pesma, kilometraža, telefon).

Projekat nije povezan sa kompanijama Mercedes-Benz, Google i Apple. Nazivi i znakovi pripadaju njihovim vlasnicima. Ne podešavaj ništa dok voziš.
