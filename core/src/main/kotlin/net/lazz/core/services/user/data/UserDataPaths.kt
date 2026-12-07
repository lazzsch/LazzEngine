package net.lazz.core.services.user.data

/**
 * Utilitário para montar caminhos de acesso dentro dos documentos do usuário.
 *
 * Esses caminhos são usados para acessar dados dentro do DataDocument
 * (ex: Mongo, Map, etc).
 *
 * Exemplo de path final:
 * "games._minecraft.username"
 */
object UserDataPaths {

    /**
     * Cria um path genérico juntando segmentos com "."
     *
     * Exemplo:
     * path("games", "_minecraft", "username")
     * → "games._minecraft.username"
     */
    fun path(vararg segments: String): String =
        buildPath(*segments)

    /**
     * Alias para path() — usado quando quer deixar explícito que está acessando a raiz.
     *
     * Exemplo:
     * root("language")
     * → "language"
     */
    fun root(vararg segments: String): String =
        path(*segments)

    /**
     * Alias semântico para dados globais do usuário.
     *
     * Não altera o path, mas melhora leitura do código.
     *
     * Exemplo:
     * global("language")
     * → "language"
     */
    fun global(vararg segments: String): String =
        path(*segments)

    /**
     * Alias semântico para dados específicos do servidor.
     *
     * (Caso tu tenha multi-server no futuro)
     *
     * Exemplo:
     * server("money")
     * → "money"
     */
    fun server(vararg segments: String): String =
        path(*segments)

    /**
     * Cria path dentro da estrutura do Minecraft:
     * games._minecraft.*
     *
     * Exemplo:
     * minecraft("username")
     * → "games._minecraft.username"
     *
     * minecraft("friends")
     * → "games._minecraft.friends"
     *
     * minecraft("punishments", "0", "reason")
     * → "games._minecraft.punishments.0.reason"
     */
    fun minecraft(vararg segments: String): String =
        path("games", "_minecraft", *segments)

    /**
     * Método interno que realmente monta o path.
     *
     * Ele faz:
     * - remove espaços
     * - remove "." extras
     * - ignora strings vazias
     *
     * Exemplo:
     * buildPath(" games ", ".username.")
     * → "games.username"
     */
    private fun buildPath(vararg segments: String): String {
        return segments
            .mapNotNull { segment ->
                segment.trim().trim('.').takeIf { it.isNotEmpty() }
            }
            .joinToString(".")
    }
}