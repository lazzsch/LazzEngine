package net.lazz.core.services.user.repository.adapter.map

import net.lazz.core.services.user.repository.adapter.*

class MapCollectionAdapter(
    private val backing: MutableMap<String, MutableMap<String, Any?>>
) : DataCollection {

    override fun find(id: String): DataDocument? =
        backing[id]?.let { MapDocumentAdapter(it) }

    override fun findBy(field: String, value: Any): DataDocument? =
        backing.values.firstOrNull { it[field] == value }?.let { MapDocumentAdapter(it) }

    override fun insert(id: String, document: DataDocument) {
        backing[id] = document.toMap().toMutableMap()
    }

    override fun update(id: String, document: DataDocument) {
        backing[id] = document.toMap().toMutableMap()
    }

    override fun updateById(id: String, document: DataDocument) {
        update(id, document)
    }
}