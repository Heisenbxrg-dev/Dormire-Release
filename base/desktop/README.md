# Dormire per Windows (tappa 1)

Una finestra desktop con lo stesso motore dell'app Android (`:api`, `:api-spotify`) e gli stessi colori.
Spotify suona in un Chrome (o Edge) avviato dall'app con un profilo suo, pilotato da `:host-cdp`.

## Provarla
1. Installa un JDK 17 o piu' recente e Google Chrome.
2. Doppio clic su `run-desktop.bat` nella cartella `base` (oppure `gradlew.bat :desktop:run -Pdesktop`).
3. La prima volta Chrome si apre su open.spotify.com: accedi li'. Il profilo resta in `%LOCALAPPDATA%\Dormire`, la volta dopo entra da solo.

Installer: `gradlew.bat :desktop:packageMsi -Pdesktop` (serve WiX 3).

## Cosa c'e' (tappa 1)
Home, Cerca, Libreria, pagine di playlist/album/artista/Brani che ti piacciono, barra del player (play/pausa,
precedente/successivo, casuale, ripeti, posizione, volume).

## Il player (come sul telefono)
`DesktopPlayer.kt` porta la logica di `SongPlayer`: un comando alla volta (vince il piu' recente), pull-back quando
un altro dispositivo prende la riproduzione, dispositivo scelto che resta (selettore nella barra), Jam lasciate stare,
tap multipli su "successivo" uniti in un salto solo, blocco e silenziamento delle pubblicita' sui dispositivi Connect,
trasferimenti rimandati a fine annuncio, e lo switch rapido ogni 3 brani su un dispositivo diverso dal PC.

## Cosa manca
File locali, testi, impostazioni, download, estensioni (tappe 2 e 3). Chrome resta una finestra a parte
mentre l'app e' aperta: l'audio esce da li'.

Non e' stata compilata ne' provata su Windows 11 dall'ambiente in cui e' stata scritta.
