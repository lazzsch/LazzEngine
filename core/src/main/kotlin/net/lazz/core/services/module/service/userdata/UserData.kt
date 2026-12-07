package net.lazz.core.services.module.service.userdata

/**
 * Marca uma classe como um UserDataProvider dentro do sistema de módulos.
 *
 * Essa annotation é usada pelo sistema para detectar automaticamente providers
 * de dados de usuário durante o scan de módulos, registrando-os no
 * UserDataProviderRegistry para carregamento automático.
 *
 *
 * ------------------------------------------------------------------------------
 * 🧠 COMO FUNCIONA
 * ------------------------------------------------------------------------------
 *
 * - O scanner (`UserDataProviderScanner`) identifica classes com essa annotation
 * - A classe DEVE implementar `UserDataProvider<T>`
 * - O tipo genérico T é detectado automaticamente (ex: MoneyData)
 * - O provider é registrado com um ID único
 * - O sistema carrega automaticamente esse data quando o jogador entra
 *
 *
 * ------------------------------------------------------------------------------
 * 📦 EXEMPLO BÁSICO
 * ------------------------------------------------------------------------------
 *
 * ```kotlin
 * data class MoneyData(
 *     var balance: Int = 0
 * )
 *
 * @UserData("money")
 * class MoneyDataProvider : UserDataProvider<MoneyData> {
 *
 *     override fun load(uuid: UUID, global: DataDocument, server: DataDocument): MoneyData {
 *         return MoneyData(0)
 *     }
 *
 *     override fun save(user: User, data: MoneyData, global: DataDocument, server: DataDocument) {
 *         global.set(UserDataPaths.global("money", "balance"), data.balance)
 *     }
 * }
 * ```
 *
 *
 * ------------------------------------------------------------------------------
 * 📦 EXEMPLO REAL (COM CONFIG)
 * ------------------------------------------------------------------------------
 *
 * ```kotlin
 * @UserData("money")
 * class MoneyDataProvider(
 *     private val fileService: FileService
 * ) : UserDataProvider<MoneyData> {
 *
 *     private val config = fileService.getYaml("modules/moneyexample/config.yml")
 *
 *     override fun load(uuid: UUID, global: DataDocument, server: DataDocument): MoneyData {
 *
 *         val default = config.get().getInt("start-balance")
 *         val balance = global.getInt(UserDataPaths.global("money", "balance")) ?: default
 *
 *         return MoneyData(balance)
 *     }
 *
 *     override fun save(user: User, data: MoneyData, global: DataDocument, server: DataDocument) {
 *         global.set(UserDataPaths.global("money", "balance"), data.balance)
 *     }
 * }
 * ```
 *
 * Se quiser jogar esse dado dentro de `games._minecraft`, use `UserDataPaths.minecraft(...)`.
 * Para campos do root do documento, use `UserDataPaths.global(...)` ou `UserDataPaths.root(...)`.
 * Para qualquer caminho arbitrário, use `UserDataPaths.path(...)`.
 *
 * Para acessar campos do root do documento:
 *
 * ```kotlin
 * val language = global.getString(UserDataPaths.root("language"))
 * val version = global.getInt(UserDataPaths.root("__V"))
 * val minecraftRoot = global.getMap(UserDataPaths.path("games", "_minecraft"))
 * ```
 *
 *
 * ------------------------------------------------------------------------------
 * ⚙️ COMPORTAMENTO
 * ------------------------------------------------------------------------------
 *
 * ✔ Registro automático no sistema
 * ✔ Carregamento automático no login do jogador
 * ✔ Persistência automática no save
 * ✔ Integração direta com UserService
 *
 *
 * ------------------------------------------------------------------------------
 * 🆔 ID DO USERDATA
 * ------------------------------------------------------------------------------
 *
 * O parâmetro `id` define a chave usada internamente para armazenar o dado.
 *
 * ```kotlin
 * @UserData("money")
 * ```
 *
 * Isso significa:
 *
 * ```kotlin
 * user.set("money", MoneyData)
 * user.get("money")
 * ```
 *
 *
 * ------------------------------------------------------------------------------
 * ⚠️ ID PADRÃO (SE NÃO DEFINIR)
 * ------------------------------------------------------------------------------
 *
 * Se o ID não for informado:
 *
 * ```kotlin
 * MoneyData -> "moneydata"
 * ```
 *
 * ⚠️ Isso pode causar inconsistências.
 *
 * ✔ RECOMENDADO: sempre definir manualmente.
 *
 *
 * ------------------------------------------------------------------------------
 * ❌ ERROS COMUNS
 * ------------------------------------------------------------------------------
 *
 * ❌ Usar annotation no lugar errado:
 *
 * ```kotlin
 * @UserData("money")
 * data class MoneyData(...)
 * ```
 *
 * 👉 Ignorado pelo sistema (não é provider)
 *
 *
 * ❌ Esquecer a annotation:
 *
 * ```kotlin
 * class MoneyDataProvider : UserDataProvider<MoneyData>
 * ```
 *
 * 👉 Nunca será registrado → data não carrega
 *
 *
 * ❌ ID inconsistente:
 *
 * ```kotlin
 * @UserData("money")
 * // mas salva como "moneydata"
 * ```
 *
 * 👉 getOrThrow irá falhar
 *
 *
 * ------------------------------------------------------------------------------
 * 💥 ERRO TÍPICO
 * ------------------------------------------------------------------------------
 *
 * ```text
 * IllegalStateException:
 * Data 'MoneyData' não carregada para user
 * ```
 *
 * 👉 Significa que o provider não foi registrado corretamente.
 *
 *
 * ------------------------------------------------------------------------------
 * 🎯 COMO USAR
 * ------------------------------------------------------------------------------
 *
 * Dentro de serviços:
 *
 * ```kotlin
 * val money = user.getOrThrow<MoneyData>()
 * money.balance += 100
 * ```
 *
 *
 * Via ModuleAPI:
 *
 * ```kotlin
 * ModuleAPI.call("moneyexampleservice", "add", uuid, 100)
 * ```
 *
 *
 * ------------------------------------------------------------------------------
 * 💡 BOAS PRÁTICAS
 * ------------------------------------------------------------------------------
 *
 * - Sempre definir o ID manualmente
 * - Manter consistência entre ID e armazenamento
 * - Separar claramente Data (estrutura) e Provider (lógica)
 * - Nunca usar @UserData fora de providers
 *
 *
 * ------------------------------------------------------------------------------
 * 🧠 RESUMO
 * ------------------------------------------------------------------------------
 *
 * `@UserData` define providers de dados de usuário que são automaticamente
 * registrados e utilizados pelo sistema durante o ciclo de vida do jogador.
 *
 * @param id Identificador único do data (ex: "money")
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class UserData(
    val id: String = ""
)
