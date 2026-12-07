package net.lazz.core.services.module.model

/**
 * Representa o módulo principal dentro do sistema de módulos.
 *
 * Um ModuleModel é equivalente a um "mini plugin" dentro do Core,
 * sendo responsável por controlar o ciclo de vida e o comportamento
 * geral do módulo.
 *
 * Cada módulo deve possuir um ID único e será gerenciado pelo ModuleService.
 *
 * ───────────────────────────────────────────────────────────────
 * 📌 RESPONSABILIDADES
 * ───────────────────────────────────────────────────────────────
 *
 * ✔ Definir a identidade do módulo (id)
 * ✔ Controlar o ciclo de vida principal
 * ✔ Orquestrar serviços internos (ModuleService)
 * ✔ Servir como ponto central do módulo
 *
 * ───────────────────────────────────────────────────────────────
 * 🔄 CICLO DE VIDA
 * ───────────────────────────────────────────────────────────────
 *
 * onLoad()   → chamado quando o módulo é carregado (setup inicial)
 * onEnable() → chamado quando o módulo é ativado (registro e inicialização)
 * onDisable()→ chamado quando o módulo é desativado (finalização leve)
 *
 * ⚠ IMPORTANTE:
 * - Não faça operações pesadas na main thread
 * - Use onEnable para registrar comandos, listeners e iniciar serviços
 * - Use onDisable apenas para lógica do módulo (cleanup geral fica no contexto)
 *
 * ───────────────────────────────────────────────────────────────
 * 💡 EXEMPLO
 * ───────────────────────────────────────────────────────────────
 *
 * class MoneyModule : ModuleModel {
 *
 *     override val id = "money"
 *
 *     override fun onEnable() {
 *         println("Módulo de dinheiro ativado")
 *     }
 *
 *     override fun onDisable() {
 *         println("Módulo de dinheiro desativado")
 *     }
 * }
 *
 * ───────────────────────────────────────────────────────────────
 * 🧠 RELAÇÃO COM OUTROS COMPONENTES
 * ───────────────────────────────────────────────────────────────
 *
 * ModuleModel (módulo principal)
 *   ├── ModuleService (lógica interna)
 *   ├── ModuleCallable (API externa)
 *   └── ModuleContext (controle de comandos/listeners/services)
 *
 * ───────────────────────────────────────────────────────────────
 * 🧠 RESUMO
 * ───────────────────────────────────────────────────────────────
 * ModuleModel é a raiz do módulo, responsável por iniciar,
 * gerenciar e finalizar tudo que pertence a ele.
 */
interface ModuleModel {

    val id: String

    fun onLoad() {}

    fun onEnable() {}

    fun onDisable() {}
}