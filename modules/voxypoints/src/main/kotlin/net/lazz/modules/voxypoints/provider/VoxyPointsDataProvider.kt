package net.lazz.modules.voxypoints.provider

import net.lazz.core.services.file.FileService
import net.lazz.core.services.module.service.userdata.UserData
import net.lazz.core.services.user.User
import net.lazz.core.services.user.data.UserDataPaths
import net.lazz.core.services.user.data.UserDataProvider
import net.lazz.core.services.user.repository.adapter.DataDocument
import net.lazz.modules.voxypoints.model.VoxyPointsData
import java.util.UUID

@UserData("voxypoints")
class VoxyPointsDataProvider(
    fileService: FileService
) : UserDataProvider<VoxyPointsData> {

    private val config = fileService.getYaml("modules/voxypoints/config.yml")
    private val balancePath = UserDataPaths.global("voxypoints", "balance")
    private val transactionsPath = UserDataPaths.global("voxypoints", "transactions")

    override fun load(
        uuid: UUID,
        global: DataDocument,
        server: DataDocument
    ): VoxyPointsData {
        val defaultBalance = config.get().getInt("start-balance", 1000).coerceAtLeast(0)
        val balance = (global.getInt(balancePath) ?: defaultBalance).coerceAtLeast(0)
        val transactions = global.getList(transactionsPath)
            ?.mapNotNull { it?.toString() }
            ?.toMutableList()
            ?: mutableListOf()

        return VoxyPointsData(
            balance = balance,
            transactions = transactions
        )
    }

    override fun save(
        user: User,
        data: VoxyPointsData,
        global: DataDocument,
        server: DataDocument
    ) {
        global.set(balancePath, data.balance.coerceAtLeast(0))
        global.set(transactionsPath, data.transactions.toList())
    }
}
