# LazzEngine V2 examples

Independent Gradle build that demonstrates the V2 module rules:

- `lazz-pvp-api` is a compile-only contract artifact. It is never installed on the server.
- `lazz-pvp` is the implementation jar. It bundles its own copy of the public API classes
  and declares `exports: [net.lazz.examples.pvp.api]`.
- `lazz-combat`, `lazz-ranking` and `lazz-arena` use `compileOnly` for the API and depend
  on `lazzpvp` with a semver range.
- `lazz-chat` is independent and is not touched by a LazzPvP reload.

## Build

```powershell
# from the repository root
.\gradlew.bat :core:coreLibJar

# from this directory
.\gradlew.bat build
```

Jars are produced in each module's `build/libs` directory. Copy only the implementation
jars (`lazz-pvp.jar`, `lazz-combat.jar`, `lazz-ranking.jar`, `lazz-arena.jar`,
`lazz-chat.jar`) to `plugins/LazzEngine/modules`.

## Demonstrate hot reload

1. Start the server with all example jars.
2. Enable `lazzpvp`, `lazzcombat`, `lazzranking`, `lazzarena` and `lazzchat`.
3. Replace `lazz-pvp.jar` with a new build (or place it as `lazzpvp.jar.pending`).
4. Run `/lazz modules reload-plan lazzpvp` and then `/lazz modules reload lazzpvp`.
5. LazzPvP and its three dependents are reloaded in dependency order; `lazzchat` keeps
   running and is not unloaded.

The engine never references these packages. `core` has no LazzPvP dependency.
