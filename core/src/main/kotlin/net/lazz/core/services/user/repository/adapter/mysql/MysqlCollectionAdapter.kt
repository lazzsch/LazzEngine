package net.lazz.core.services.user.repository.adapter.mysql

import net.lazz.core.services.user.repository.adapter.*
import org.bson.Document
import java.sql.Connection
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class MysqlCollectionAdapter(
    private val connection: Connection,
    private val table: String
) : DataCollection {

    private val gson = Gson()

    override fun find(id: String): DataDocument? {
        val stmt = connection.prepareStatement("SELECT data FROM $table WHERE uuid = ?")
        stmt.setString(1, id)

        val rs = stmt.executeQuery()
        if (!rs.next()) return null

        val json = rs.getString("data")
        return MysqlDocumentAdapter(fromJson(json))
    }

    override fun findBy(field: String, value: Any): DataDocument? {
        val stmt = connection.prepareStatement("SELECT data FROM $table")
        val rs = stmt.executeQuery()

        while (rs.next()) {
            val json = rs.getString("data")
            val map = fromJson(json)

            if (map[field] == value) {
                return MysqlDocumentAdapter(map)
            }
        }

        return null
    }

    override fun insert(id: String, document: DataDocument) {
        val stmt = connection.prepareStatement(
            "INSERT INTO $table (uuid, data) VALUES (?, ?) ON DUPLICATE KEY UPDATE data = VALUES(data)"
        )

        stmt.setString(1, id)
        stmt.setString(2, gson.toJson(document.toMap()))
        stmt.executeUpdate()
    }

    override fun update(id: String, document: DataDocument) {
        val stmt = connection.prepareStatement(
            "UPDATE $table SET data = ? WHERE uuid = ?"
        )

        stmt.setString(1, gson.toJson(document.toMap()))
        stmt.setString(2, id)
        stmt.executeUpdate()
    }

    override fun updateById(id: String, document: DataDocument) {
        update(id, document)
    }

    private fun fromJson(json: String): MutableMap<String, Any?> {
        val type = object : TypeToken<MutableMap<String, Any?>>() {}.type
        return gson.fromJson(json, type) ?: mutableMapOf()
    }
}