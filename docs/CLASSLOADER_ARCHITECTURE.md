# Class Loader Architecture

## Resolution order

`ModuleClassLoader.loadClass(name)` uses this order:

1. already loaded class (`findLoadedClass`);
2. an exported package of a declared dependency (owner loader);
3. parent-first platform namespaces (`java.*`, `javax.*`, `kotlin.*`, `org.bukkit.*`,
   `io.papermc.*`, `net.lazz.core.*`, `net.lazz.shaded.*`, ...);
4. the module's own jar (child-first, including bundled private libraries);
5. the parent loader as a final fallback.

Step 2 is the identity rule. If LazzCombat depends on LazzPvP and LazzPvP exports
`net.lazz.examples.pvp.api`, then `LazzCombat`'s loader asks LazzPvP's loader for that
class. Both modules see the same `Class<?>` object.

```mermaid
flowchart TD
    Req[loadClass name] --> Loaded{Already loaded?}
    Loaded -- yes --> Return[Return class]
    Loaded -- no --> Shared{Name in a declared<br/>exported package?}
    Shared -- yes --> Owner[Delegate to owning module loader]
    Shared -- no --> ParentFirst{Parent-first namespace?}
    ParentFirst -- yes --> Parent[Parent loader]
    ParentFirst -- no --> Own{findClass in module jar?}
    Own -- yes --> Return
    Own -- no --> Parent
```

## Why not a global API loader?

A global loader loaded with every API jar creates one of two failures:

- it cannot represent two incompatible versions of the same package; or
- it loads a different `Class` from the provider's copy, causing `ClassCastException`,
  `NoSuchMethodError` and `LinkageError`.

V2 resolves packages per consumer from its declared dependencies. The owner is unique
among active modules. Duplicate exports are rejected at load/validation time.

## Private libraries

Because step 4 is child-first, two modules can bundle different versions of a private
library. They are isolated. Do **not** put a shared contract in a private package: the
contract must be exported by exactly one module and imported as `compileOnly` by
consumers.

## API artifacts

Each module owns its API:

```
lazz-pvp/
  lazz-pvp-api/   -> compileOnly contract artifact, published to Maven
  lazz-pvp/       -> implementation jar, installed on the server
```

The implementation jar must contain the API classes (consumers only install the
implementation jar). A consumer must not shade/copy another module's API classes.
`ApiCompatibilityChecker` rejects an update that removes public classes/members from
exported packages when active dependents exist.

## Generations and unloading

A load increments the module generation and creates a new `ModuleClassLoader`.
`SharedApiRegistry` records `(owner, generation, packages, loader)`. On unload:

1. shared ownership is removed;
2. the loader class cache is cleared;
3. the loader is closed;
4. services and listeners from that generation are already unregistered.

SAFE reload unloads dependents before the provider, so no active consumer keeps an old
API loader. ISOLATED is rejected when any dependent exists.

## Class loader diagnostics

`ModuleService.diagnose(id)` exposes parent, shared package, URL, closed flag, cached
class count and outgoing package ownership. `ModuleClassLoader.describe()` is the
underlying snapshot.

## Not supported

- LIVE_SWAP with a stable API loader generation. It requires indirect references or
  proxies and was intentionally not shipped.
- Delegating a package that two active modules both export. The engine rejects it.
- Replacing an open jar file in place on Windows. V2 unloads before swapping the jar.
