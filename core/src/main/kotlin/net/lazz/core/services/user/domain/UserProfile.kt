package net.lazz.core.services.user.domain

class UserProfile(
    private var name: String,
    private val premium: Boolean
) {

    fun getName(): String = name

    fun setName(name: String) {
        this.name = name
    }

    fun isPremium(): Boolean = premium
}