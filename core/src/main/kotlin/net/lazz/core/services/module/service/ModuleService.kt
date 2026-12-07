package net.lazz.core.services.module.service

/**
 * Representa um componente interno de um módulo com ciclo de vida controlado.
 *
 * Diferente de uma classe comum, um ModuleService é gerenciado pelo sistema de módulos,
 * permitindo inicialização e finalização organizadas junto ao módulo principal.
 *
 * ───────────────────────────────────────────────────────────────
 * 📌 QUANDO USAR
 * ───────────────────────────────────────────────────────────────
 * Utilize ModuleService quando a classe:
 *
 * ✔ Possui estado interno (cache, mapas, dados em memória)
 * ✔ Precisa inicializar recursos (conexões, arquivos, tarefas)
 * ✔ Precisa liberar recursos no desligamento
 * ✔ Executa lógica contínua ou estruturada dentro do módulo
 *
 * ───────────────────────────────────────────────────────────────
 * ❌ QUANDO NÃO USAR
 * ───────────────────────────────────────────────────────────────
 * NÃO use ModuleService para:
 *
 * ✖ Classes utilitárias (helpers)
 * ✖ Lógicas simples e stateless
 * ✖ Funções isoladas sem necessidade de lifecycle
 *
 * Nesses casos, prefira classes normais.
 *
 * ───────────────────────────────────────────────────────────────
 * 🔄 CICLO DE VIDA
 * ───────────────────────────────────────────────────────────────
 *
 * onLoad()   → chamado quando o módulo é carregado
 * onEnable() → chamado quando o módulo é ativado
 * onDisable()→ chamado quando o módulo é desativado
 *
 * ───────────────────────────────────────────────────────────────
 * 💡 EXEMPLOS DE USO
 * ───────────────────────────────────────────────────────────────
 *
 * 1. Cache:
 * class CacheService : ModuleService {
 *     private val cache = HashMap<String, Any>()
 *
 *     override fun onEnable() {
 *         cache.clear()
 *     }
 *
 *     override fun onDisable() {
 *         cache.clear()
 *     }
 * }
 *
 * 2. Task automática:
 * class AutoSaveService : ModuleService {
 *
 *     override fun onEnable() {
 *         startTask()
 *     }
 *
 *     override fun onDisable() {
 *         stopTask()
 *     }
 * }
 *
 * 3. Conexão:
 * class DatabaseService : ModuleService {
 *
 *     override fun onEnable() {
 *         connect()
 *     }
 *
 *     override fun onDisable() {
 *         disconnect()
 *     }
 * }
 *
 * ───────────────────────────────────────────────────────────────
 * 🧠 RESUMO
 * ───────────────────────────────────────────────────────────────
 * ModuleService é usado para estruturar módulos complexos,
 * garantindo organização, controle de lifecycle e facilidade de manutenção.
 */
interface ModuleService {

    fun onLoad() {}

    fun onEnable() {}

    fun onDisable() {}
}