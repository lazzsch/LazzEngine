package net.lazz.core.services.user.repository.adapter.file

import net.lazz.core.services.database.driver.file.FileDatabaseEngine
import net.lazz.core.services.user.repository.adapter.*

class FileCollectionAdapter(
    private val engine: FileDatabaseEngine
) : DataCollection {

    override fun find(id: String): DataDocument? {
        return engine.load(id)?.let { FileDocumentAdapter(it) }
    }

    override fun findBy(field: String, value: Any): DataDocument? {
        return engine.findBy(field, value)?.let { FileDocumentAdapter(it) }
    }

    override fun insert(id: String, document: DataDocument) {
        engine.save(id, document.toMap())
    }

    override fun update(id: String, document: DataDocument) {
        engine.save(id, document.toMap())
    }

    override fun updateById(id: String, document: DataDocument) {
        engine.save(id, document.toMap())
    }

    override fun invalidate(id: String) {
        engine.invalidate(id)
    }
}
