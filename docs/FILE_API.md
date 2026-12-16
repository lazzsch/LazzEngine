# File API

`FileServiceApi` manages YAML and JSON files under the Core data directory
(`plugins/LazzEngine/`). Modules use it for their own configuration and language files
instead of opening files directly.

## Contract

```kotlin
interface FileServiceApi {
    fun getYaml(path: String): FileObjectApi
    fun getJson(path: String): FileObjectApi
    fun unloadFolderSafe(path: String)
    fun unloadFolderNoSave(path: String)
}

interface FileObjectApi {
    fun get(): Any
    fun reload(): FileObjectApi
    fun save(): FileObjectApi
    fun ensureDefaults(force: Boolean = false): FileObjectApi
    fun yaml(): YamlConfiguration
    fun json(): JsonObject
    fun getString(path: String): String
    fun getInt(path: String): Int
    fun getBoolean(path: String): Boolean
    fun set(path: String, value: Any?): FileObjectApi
    fun invalidate()
}
```

Paths are relative to the Core data folder and use `/` separators. Both `getYaml` and
`getJson` return the same cached `FileObject` for the same path/type.

## Module configuration convention

Module resources use the module id prefix and are extracted to
`plugins/LazzEngine/modules/<id>/`. Recommended layout:

```text
Jar:
<id>/config.yml
<id>/messages/en_us.json
<id>/messages/pt_br.json

Runtime:
plugins/LazzEngine/modules/<id>/config.yml
plugins/LazzEngine/modules/<id>/messages/en_us.json
plugins/LazzEngine/modules/<id>/messages/pt_br.json
```

Module code accesses it through FileService:

```kotlin
val config = files.getYaml("modules/mymodule/config.yml").ensureDefaults()
```

The bundled `<id>/config.yml` becomes the default; if the runtime file does not exist it
is created from the resource. Existing values are preserved by YAML defaults; `force =
true` can overwrite defaults explicitly.

## Reading, writing and reloading

```kotlin
val config = files.getYaml("modules/mymodule/config.yml").ensureDefaults()

val enabled = config.getBoolean("enabled")
val count = config.getInt("count")
val label = config.getString("label").ifBlank { "default" }

config.set("count", count + 1).save()
config.reload()
```

JSON:

```kotlin
val data = files.getJson("modules/mymodule/state.json").ensureDefaults()
val node = data.json()
data.set("value", 42).save()
```

- `yaml()` returns the cached `YamlConfiguration`; `json()` returns `JsonObject`.
- `set(...)` mutates the cached object; `save()` writes it to disk.
- `reload()` re-reads the file and reapplies bundled defaults; `invalidate()` marks a
  cached file object unusable and is used by folder unload.
- `get()` returns the raw underlying YAML/JSON object.
- `unloadFolderSafe(path)` saves cached files in a folder and removes them from cache
  (asynchronously unless the Core is stopping).
- `unloadFolderNoSave(path)` invalidates and removes cached entries without saving.

Missing keys on `getString`/`getInt`/`getBoolean` return `""`, `0`, `false` (FileObject
behavior). There are no public default-value parameters in `FileObjectApi`.

## Java example

```java
FileServiceApi files = ...;
FileObjectApi config = files.getYaml("modules/mymodule/config.yml").ensureDefaults(false);
String label = config.getString("label");
if (label.isBlank()) label = "default";
config.set("label", "updated").save();
```

## Guarantees and limitations

- Saves are direct file writes through the YAML/JSON adapters. They are **not** an atomic
  write/rename transaction and do not provide fsync or crash-atomic guarantees.
- YAML stores values using Bukkit `YamlConfiguration`; JSON stores `JsonObject` through
  Gson. JSON bundled defaults are merged recursively without overwriting existing keys.
- Module resources are extracted once; existing runtime files are not overwritten by the
  default extraction path.
- Public file methods are synchronous. Heavy file I/O should be run on an async task,
  with only final Bukkit/config mutations marshalled back to the main thread.
- Files are ordinary server files; protect `plugins/LazzEngine/` with filesystem
  permissions. Credentials such as database passwords or webhooks must not be committed
  to source control; use environment variables for Discord webhooks.

See [Language API](LANGUAGE_API.md) for the JSON language layout and
[Configuration](CONFIGURATION.md) for Core config files.
