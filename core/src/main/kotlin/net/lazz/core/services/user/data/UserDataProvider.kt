package net.lazz.core.services.user.data

import net.lazz.core.services.user.User
import net.lazz.core.services.user.repository.adapter.DataDocument
import java.util.UUID

/**
 * Interface base para qualquer dado customizado do usuário.
 *
 * Cada módulo pode implementar isso para salvar/carregar dados próprios.
 *
 * Exemplo:
 * - MoneyData
 * - RankData
 * - SettingsData
 */
interface UserDataProvider<T : Any> {

    /**
     * Carrega os dados do usuário a partir do banco.
     *
     * @param uuid UUID do jogador
     * @param global Documento global (compartilhado entre servidores)
     * @param server Documento específico do servidor
     *
     * @return Objeto tipado com os dados carregados
     *
     * Exemplo:
     *
     * override fun load(...) {
     *     val money = global.getInt(UserDataPaths.minecraft("money")) ?: 0
     *     return MoneyData(money)
     * }
     */
    fun load(uuid: UUID, global: DataDocument, server: DataDocument): T

    /**
     * Salva os dados do usuário no banco.
     *
     * @param user Instância do usuário
     * @param data Dados que foram carregados/modificados
     * @param global Documento global
     * @param server Documento do servidor
     *
     * Exemplo:
     *
     * override fun save(...) {
     *     global.set(UserDataPaths.minecraft("money"), data.balance)
     * }
     */
    fun save(user: User, data: T, global: DataDocument, server: DataDocument)
}