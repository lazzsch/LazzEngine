package net.lazz.modules.voxypoints.model

import net.lazz.core.services.module.service.userdata.UserData

@UserData("voxypoints")
data class VoxyPointsData(
    var balance: Int = 0,
    var transactions: MutableList<String> = mutableListOf()
)
