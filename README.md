# Abyss (Made in Abyss inspired) — Fabric 1.20.1

A giant hole at **0, 0** in an all-ocean Overworld. The surface uses a Deep Ocean biome and ocean-only
terrain; the raised Abyss rim remains as the central landform. Each Abyss layer is its **own dimension**,
and the dimensions are stacked with **Immersive Portals** vertical connecting portals, so you can look
down into the next layer and climb/fall/fly between them with **no loading screen**.

```
Overworld (y 320 .. -64)      Deep Ocean around the raised Abyss rim; hole carved at 0,0
   │  floor portal  ⇅  ceiling portal
abyss:layer_1  (y 1024 .. 0)  Edge of the Abyss
   │
abyss:layer_2  (y 1024 .. 0)  Forest of Temptation
   │
abyss:layer_3  (y 1024 .. 0)  Great Fault
   │
abyss:layer_4  (y 1024 .. 0)  Goblet of Giants
   │
abyss:layer_5  (y 1024 .. 0)  Sea of Corpses
   │
abyss:layer_6  (y 1024 .. 0)  Capital of the Unreturned
   │
abyss:layer_7  (y 1024 .. 0)  Final Maelstrom
```

## How it stays seamless
`AbyssShape` defines the hole with one global **depth** value (`Overworld: depth = -y`,
`Layer: depth = depth_offset + (1024 - y)`), so the wall shape continues exactly across every portal.

## Run
```powershell
.\gradlew.bat runClient
```
Immersive Portals is pulled in automatically for the dev client. Deep Ocean is selected by default.
Create a **new world** to get the all-ocean terrain, then:

```
/tp @s 160 100 0                                   # stand at the rim
/execute in abyss:layer_1 run tp @s 0 900 0        # jump straight into layer 1
/execute in abyss:layer_2 run tp @s 0 900 0        # layer 2
```

## Build
```powershell
.\gradlew.bat build      # -> build/libs/abyss-0.1.0.jar
```
Players need **Fabric API** and **Immersive Portals 3.3.x for 1.20.1** installed alongside this mod.

The ocean setting is `overworld.single_biome_deep_ocean=true` in `config/abyss.properties`.
Existing chunks keep their old terrain; newly generated chunks use the ocean terrain.

## Adding a layer
1. Add `data/abyss/dimension/layer_8.json` with `depth_offset` = previous offset + 1024.
2. Set `has_floor: false` on layer 7.
3. Add `LAYER_8` to `AbyssMod` and to `AbyssPortals.STACK`.
4. Give the new depth range its own look in `AbyssShape.baseRadius` / `maxLedgeReach`.
