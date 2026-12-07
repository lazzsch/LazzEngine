package net.lazz.core.services.user.repository.adapter

fun create(collection: Any): DataCollection {
    return when (collection) {

        is DataCollection -> collection

        else -> throw IllegalArgumentException("Unsupported collection: ${collection::class}")
    }
}