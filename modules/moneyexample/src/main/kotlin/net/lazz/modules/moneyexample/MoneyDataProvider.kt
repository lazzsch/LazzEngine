package net.lazz.modules.moneyexample

import net.lazz.core.services.file.FileService
import net.lazz.core.services.module.service.userdata.UserData
import net.lazz.core.services.user.data.UserDataPaths
import net.lazz.core.services.user.User
import net.lazz.core.services.user.data.UserDataProvider
import net.lazz.core.services.user.repository.adapter.DataDocument
import java.util.UUID

data class MoneyData(
    var balance: Int = 0
)

@UserData("money")
class MoneyDataProvider(
    fileService: FileService
) : UserDataProvider<MoneyData> {

    private val config = fileService.getYaml("modules/moneyexample/config.yml")
    private val balancePath = UserDataPaths.minecraft("money", "balance")

    override fun load(
        uuid: UUID,
        global: DataDocument,
        server: DataDocument
    ): MoneyData {

        val default = config.get().getInt("start-balance")

        val balance = global.getInt(balancePath) ?: default

        return MoneyData(balance)
    }

    override fun save(
        user: User,
        data: MoneyData,
        global: DataDocument,
        server: DataDocument
    ) {
        global.set(balancePath, data.balance)
    }
}
