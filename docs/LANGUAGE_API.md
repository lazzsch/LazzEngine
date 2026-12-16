# Language API

LazzEngine provides a native JSON translation system owned by `LanguageService`. Modules
do not need their own language manager.

## Contract

```kotlin
interface LanguageServiceApi {
    val defaultLanguage: String
    fun getMessage(
        moduleId: String,
        lang: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): String
    fun getMessageList(
        moduleId: String,
        lang: String,
        key: String,
        vararg placeholders: Pair<String, Any>
    ): List<String>
    fun reloadModule(moduleId: String)
    fun unloadModule(moduleId: String)
}
```

Inject `LanguageServiceApi` or resolve it through `context.requireService(...)`.

## File layout

Core translations:

```text
plugins/LazzEngine/messages/
|- en_us.json
`- pt_br.json
```

Module translations are stored under the module data directory:

```text
plugins/LazzEngine/modules/<module-id>/messages/
|- en_us.json
`- pt_br.json
```

Inside the module jar, resources use the module id as the top-level folder:

```text
<module-id>/messages/en_us.json
<module-id>/messages/pt_br.json
```

They are extracted on module load to the module directory. `LanguageService` reloads the
module translations when the module enables and removes them on unload.

## Key structure

Keys are dot-separated nested JSON objects. Values may be strings or arrays for
`getMessageList`.

```json
{
  "hello": {
    "greeting": "Hello, {player}!",
    "menu": {
      "title": "&bHelloWorld",
      "lore": [
        "&7Welcome, {player}",
        "&7Click to continue"
      ]
    }
  }
}
```

`&` color codes are converted to `§` by the language service. Placeholders use
`{name}` and are replaced from the `Pair<String, Any>` list. Values are converted with
`toString()`.

## Resolution and fallback

When resolving a key for `(moduleId, lang)`:

1. requested language in the module's translations;
2. module's translation in the configured default language;
3. global requested language (merged core/module definitions);
4. global default language.

If no JSON or key exists, the service returns `§cMissing: <key>` and logs a debug line.
`defaultLanguage` is loaded from `config.yml` (`language-default`, default `pt_br`).

## Examples

### Kotlin

```kotlin
class HelloModule(
    context: ModuleContext,
    private val language: LanguageServiceApi
) : AbstractModule("hellomodule", context) {

    override fun onEnable() {
        val message = language.getMessage(
            "hellomodule",
            "en_us",
            "hello.greeting",
            "player" to "Alex"
        )
        context.logger.info(message)
    }
}
```

Menu usage often resolves the player's language through `UserServiceApi`:

```kotlin
val lang = users.getLanguage(player.uniqueId)
val title = language.getMessage("hellomodule", lang, "hello.menu.title")
```

### Java

```java
LanguageServiceApi language = ...;
String message = language.getMessage(
    "hellomodule",
    "en_us",
    "hello.greeting",
    new kotlin.Pair<>("player", "Alex")
);
```

In Java, Kotlin varargs of `Pair` are passed as `new Pair<>(key, value)` elements (or a
`Pair[]` array). For lists, use `getMessageList` and iterate the result.

## Lifecycle and reload

- Core translations load during `LanguageService` `@OnLoad`.
- Module translations load from extracted files; `reloadModule(id)` reloads only that
  module's folder.
- `unloadModule(id)` removes module entries and rebuilds merged global maps.
- Translation files are ordinary JSON files in the module data folder; editing them and
  reloading the module (or calling `reloadModule`) updates the cache.
- Language files are not hot-reloaded automatically by the Core file service; request a
  reload explicitly.

## Menu integration

Core menus resolve text through the language service and player language. Modules
building SmartInventory items should resolve translated names/lore at render time using
the viewer's language, then pass the resulting strings to ItemStack metadata.
