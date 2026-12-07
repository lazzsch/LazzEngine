package net.lazz.modules.sharkautopickup.provider

import net.lazz.core.services.module.service.userdata.UserData
import net.lazz.core.services.user.data.UserDataPaths
import net.lazz.core.services.user.User
import net.lazz.core.services.user.data.UserDataProvider
import net.lazz.core.services.user.repository.adapter.DataDocument
import java.util.UUID

@UserData("sharkautopickup")
class AutoPickupDataProvider : UserDataProvider<AutoPickupData> {

    private val pickupPath = UserDataPaths.global("sharkautopickup", "pickup")
    private val sellPath = UserDataPaths.global("sharkautopickup", "sell")

    override fun load(uuid: UUID, global: DataDocument, server: DataDocument): AutoPickupData {
        return AutoPickupData(
            pickup = global.getBoolean(pickupPath) ?: false,
            sell = global.getBoolean(sellPath) ?: false
        )
    }

    override fun save(user: User, data: AutoPickupData, global: DataDocument, server: DataDocument) {
        global.set(pickupPath, data.pickup)
        global.set(sellPath, data.sell)
    }
}
