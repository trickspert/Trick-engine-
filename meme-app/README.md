# Chess Memes (Android)

An Android app that recreates chess memes and turns them into playable boss fights. The memes themselves show no text: no captions, no watermarks.

**APK:** `dist/ChessMemes.apk`. It runs on Android 5.0 and later and is signed with a debug key. Sideload it by allowing "install unknown apps" for your file manager or browser.

## What's in the menu

| Entry | What it does |
|---|---|
| **Play: Levy, I'm Sorry** | The board from the clip, but you move white by real chess rules. Levy never moves. After every move he fires two eye lasers, usually at the piece you just moved, or at the checking piece if you put him in check. To win, he has to still be in check after his laser, using a double check or a battery. You lose when he has lasered everything. |
| **Play: Chess Dragon** | The blue board from the clip. You move white while the piece dragon hovers overhead. Land a piece in its shadow (the three red squares) to damage it. Every second move it roars, flies off the top of the screen and dives back down onto one of your pieces. At zero health it falls apart. |
| **Levy, I'm Sorry** | Recreates the clip. Levy is the black king on e8, and every time white moves, he lasers the piece, 16 times in all, until the board is empty. |
| **Levy Rage Mode** | Same idea, but he zaps three pieces per turn. |
| **Chess Dragon** | Recreates the second clip. Black's whole army flies together into a dragon made of chess pieces. It has a knight head, a king crown, a glowing red eye, flapping wings, and a tail that ends in a pawn. It hovers over white, and the screen goes dark when it roars. |
| **My Meme** | Uses the face, laser colour, board and speed from the Meme Maker. White plays random legal moves and the face zaps everything. |
| **Boss: Levy's Army** | A real game of chess with full rules, where you play white. Levy's army plays back using a small alpha-beta engine. Every 4 boss moves he charges up and fires lasers from the eyes on his portrait and on his king, deleting one of your pieces. Checkmate him to win. |
| **Boss: Dragon's Army** | A real game against the dragon's army. Every 5 boss moves the dragon roars and burns one of your pieces with a fireball. When you checkmate it, it falls apart. |
| **Meme Maker** | Lets you pick any face from the gallery, a laser colour, a board theme (brown, blue or green) and a speed. The face is also used in Boss: Levy. |
| **Import meme script** | Loads a `.json` meme file, which then gets its own button. Long-press an imported meme to delete it. |
| **Request a new meme** | Send a new clip to Claude and it becomes another entry here. |

The boss screens have no text either. The red bar is the boss's material, the blue bar is yours, and the pips count down to the next attack. Win, lose and draw are shown with animations. Tap outside the board for replay and exit buttons.

## Meme script format (`assets/memes/*.json` or imported)

```json
{
  "title": "Levy, I'm Sorry",
  "theme": "brown",
  "setup": "4A3/8/8/8/8/8/PPPPPPPP/RNBQKBNR",
  "laserColor": "#FF1A1A",
  "stepMs": 1550,
  "loop": true,
  "steps": [
    {"move": "e2e4", "zap": ["e4"]},
    {"zap": ["f1"]},
    {"move": "e1g1", "zap": ["a2", "b2"]}
  ]
}
```

* `setup`: the board part of a FEN string. `A` is the avatar king, which is drawn with the face.
* `theme`: `brown`, `blue` or `green`.
* Each step plays an optional `move` and then fires a laser at every square in `zap`. A king moving two squares castles, and a pawn on the last rank becomes a queen.
* `stepMs`: the length of one step in milliseconds, clamped to 300–6000.

## Build

The build doesn't use Gradle. It only needs the Ubuntu SDK packages:

```sh
sudo apt-get install android-sdk-platform-23 aapt dalvik-exchange zipalign apksigner
./build.sh                      # -> dist/ChessMemes.apk
```

It compiles against API 23 and targets SDK 34, with a minimum of SDK 21. The Java code is plain Java 8, so `dx` can dex it. It uses no lambdas and no AndroidX.

## Tests and previews

* `tests/PerftTest.java`: perft node counts for three standard positions, plus an engine self-play smoke test.

  ```sh
  javac -d /tmp/pt src/com/trick/chessmemes/Chess.java tests/PerftTest.java && java -cp /tmp/pt PerftTest
  ```
* `tools/preview/run.sh`: renders frames of every scene on the desktop JVM into `build/preview/shots/`, with no emulator. It compiles the real scene code against a small Java2D stand-in for `android.graphics`. This only checks how things look. It is not a check of on-device behaviour.

## Credits

* Chess pieces: "cburnett" set by Colin M.L. Burnett, CC BY-SA 3.0. The SVG sources are in `third_party/cburnett/` and were rasterised with `tools/render_pieces.js`.
* Avatar: the cartoon face supplied for this project (`res/drawable-nodpi/avatar_levy.png`).
* Sounds: the laser and move sounds are cut from the supplied Levy clip by `tools/cut_clip_sounds.py`. The rest are synthesised by `tools/make_sounds.py`. Nothing is taken from the dragon clip, whose audio is a continuous track.
