package net.lazz.core.services.user.repository.adapter

interface DataCollection {

    fun find(id: String): DataDocument?

    fun findBy(field: String, value: Any): DataDocument?

    fun insert(id: String, document: DataDocument)

    fun update(id: String, document: DataDocument)

    fun updateById(id: String, document: DataDocument)

    fun invalidate(id: String) {}
}
