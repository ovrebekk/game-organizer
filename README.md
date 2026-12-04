# Drageridder Levels

An Android app for creating and showing levels for *Drageridderne*. A level is a set of physical
room cards laid out on a grid and joined by doors, with monsters, rewards and traps on them.

## Build and run

1. Open this folder in **Android Studio** (Ladybug or newer) using File → Open.
2. Let Gradle sync. It downloads Gradle 8.11.1, AGP 8.7.3, Kotlin 2.0.21 and Compose.
3. Plug in a phone with USB debugging on, or start an emulator, then press **Run**.

From the command line you can run `./gradlew assembleDebug`. The APK ends up in
`app/build/outputs/apk/debug/`. Run the generator tests with `./gradlew test`.

Requires Android 7.1 (API 25) or newer.

## Using the app

| Tab | What it's for |
|---|---|
| **Cards** | Describe the room cards in your box: name, width × height in grid squares, room or corridor, and how many copies you own. |
| **Monsters** | Monster, reward and trap tokens with a strength (1–10) and how many you own. |
| **Level** | Tap **Generate** to choose settings and build a level. The map shows the cards as you would lay them on the table. |
| **Saved** | Saved levels. Tap one to open it. |

On the map:

- Tap a card to select it. The panel at the bottom lets you make it the entrance, an exit or a normal card, and add or remove tokens.
- Tap a token, then tap an empty square, to move it.
- Pinch to zoom and drag to pan.
- Use **Undo** to step back through your edits. **Info** shows a setup list: which cards and tokens to take out of the box, and what each room links to. **Share** sends that list as text.

### Doors

Each door on the map has a symbol that tells you how it works at the table:

| Symbol | Door | At the table |
|---|---|---|
| Solid brown bar | Normal | Open it as usual. |
| Dashed purple outline | Hidden | Don't put it on the table yet. It appears only when a player succeeds at a search throw nearby. |
| Dark bar with a gold keyhole | Locked | Opens only on a successful break-door throw. |
| Red warning triangle beside the door | Trapped | Can be added to any door type. The trap may hurt whoever tries to open the door. |

The generator never puts a hidden door on the way from the entrance to an exit, so a level can
always be finished without finding a secret door. Hidden doors end up leading to side rooms and
loops instead. With **Safe entrance** on, the entrance card's doors are never trapped. Select a
card to see its doors and change any door's type or trap by hand.

The app only shows which doors are hidden, locked or trapped. The search, break-door and trap
throws themselves are made at the table.

Generator settings: number of cards, exits, extra connections (loops), branching, the number of
monsters, rewards and traps, the chance of each door being hidden, locked or trapped, difficulty, whether the strongest monster guards the exit, whether the
entrance is kept safe, and an optional seed. The same seed and settings always give the same level.
**Re-roll tokens & doors** keeps the layout and places the monsters, rewards and traps again, and
picks new door types.

## How generation works

`app/src/main/java/no/drageridder/levels/generator/`

1. **Layout (`LevelGenerator`)**. The level starts with the entrance card at (0, 0). It then grows a
   tree: it picks an existing card (the newest one for winding paths, or a random one for more
   branches), a side and a door square, and then a card type from the remaining inventory,
   weighted by how many copies are left. It tries both orientations and every offset that keeps
   the door square on the new card's edge, and places the card if nothing overlaps. Corridors only
   get doors on their short ends. Cards have a door limit: corridors 2, 1×1 rooms 3, rooms up to
   4 squares 4, bigger rooms 5.
2. **Loops**. It adds extra doors between cards that touch but aren't directly connected. It
   prefers pairs that are far apart in the graph, so the loops are meaningful.
3. **Exits**. Each exit is scored by its distance (in doors) from the entrance and its distance
   from exits already chosen, with a bonus for rooms and dead ends.
4. **Content (`ContentPlacer`)**. Each card's depth is its distance from the entrance divided by the
   deepest card. Monsters prefer rooms and deeper cards, and their strength follows depth, shifted
   by difficulty. The strongest monster can guard the main exit. Rewards prefer dead ends and
   rooms with monsters in them. Traps prefer corridors. The generator never uses more cards or
   tokens than you own, and it warns you when it can't fit everything you asked for.
5. **Doors (`DoorPlacer`)**. Each door is rolled against the hidden, locked and trapped chances.
   Doors on the shortest way from the entrance to each exit can't be hidden. Door types never
   change the layout or the tokens, so the same seed gives the same map with or without them.

The level is a graph: `cards` are nodes, `doors` are edges, and each card has a `role` (entrance,
exit or normal). Every door records the grid square and side it sits on, so the map can be drawn
exactly as you'd lay it out.

## Project layout

```
app/src/main/java/no/drageridder/levels/
  model/Model.kt            Card types, placed cards, doors, tokens, settings, defaults
  generator/LevelGenerator  Layout, loops and exits
  generator/ContentPlacer   Monsters, rewards and traps, plus LevelEditor (manual edits)
  generator/DoorPlacer      Hidden, locked and trapped doors
  data/Storage.kt           JSON save/load (config.json and levels/*.json in app storage)
  ui/                       Compose screens, map canvas and ViewModel
app/src/test/               Generator tests (no overlaps, inventory respected, corridors
                            only have doors on their ends, every card reachable,
                            same seed gives the same level, hidden doors never
                            cut off an exit, door chances respected)
```

The model and generator are plain Kotlin with no Android dependencies, so you can reuse them,
for example in a desktop or web version.
