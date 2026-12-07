package net.lazz.core.api

import net.lazz.api.service.DataCollectionApi
import net.lazz.api.service.DataDocumentApi
import net.lazz.core.services.user.repository.adapter.DataCollection
import net.lazz.core.services.user.repository.adapter.DataDocument

internal class ApiDataCollectionAdapter(private val delegate: DataCollection) : DataCollectionApi {
    override fun find(id: String): DataDocumentApi? = delegate.find(id)?.let(::ApiDataDocumentAdapter)
    override fun findBy(field: String, value: Any): DataDocumentApi? = delegate.findBy(field, value)?.let(::ApiDataDocumentAdapter)
    override fun insert(id: String, document: DataDocumentApi) = delegate.insert(id, InternalDataDocumentAdapter(document))
    override fun update(id: String, document: DataDocumentApi) = delegate.update(id, InternalDataDocumentAdapter(document))
    override fun updateById(id: String, document: DataDocumentApi) = delegate.updateById(id, InternalDataDocumentAdapter(document))
    override fun invalidate(id: String) = delegate.invalidate(id)
}

internal class ApiDataDocumentAdapter(private val delegate: DataDocument) : DataDocumentApi {
    override fun get(key: String) = delegate.get(key)
    override fun getString(key: String) = delegate.getString(key)
    override fun getInt(key: String) = delegate.getInt(key)
    override fun getLong(key: String) = delegate.getLong(key)
    override fun getDouble(key: String) = delegate.getDouble(key)
    override fun getBoolean(key: String) = delegate.getBoolean(key)
    override fun getMap(key: String) = delegate.getMap(key)
    override fun getList(key: String) = delegate.getList(key)
    override fun set(key: String, value: Any?) = delegate.set(key, value)
    override fun contains(key: String) = delegate.contains(key)
    override fun remove(key: String) = delegate.remove(key)
    override fun toMap() = delegate.toMap()
    override fun getObjectId(key: String) = delegate.getObjectId(key)
}

internal class InternalDataDocumentAdapter(private val delegate: DataDocumentApi) : DataDocument {
    override fun get(key: String) = delegate.get(key)
    override fun set(key: String, value: Any?) = delegate.set(key, value)
    override fun toMap() = delegate.toMap()
}
