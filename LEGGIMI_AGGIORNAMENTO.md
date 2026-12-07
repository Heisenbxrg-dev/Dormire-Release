# Dormire – fix riproduzione

Sostituisce 2 file con la versione originale di Revera 1.0.4 (che riproduce correttamente):

- base/app/src/main/java/com/music/spotui/di/SongPlayer.kt
- base/api-spotify/src/main/kotlin/app/myspoti/spotify/SpotifyPlayer.kt

Rimosse le modifiche extra "brano passato a PS5/TV/speaker" (phonePlays, handBack, outsideTransport),
che deviavano play/pausa/skip/seek dal motore del telefono. Aspetto grafico invariato.

Come applicare: estrai lo zip sopra la cartella del repo (sovrascrivi), commit + push su main.
Licenza e crediti (GPL-3.0, Revera -> Myspoti/Orpheon) invariati.
