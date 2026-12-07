package net.lazz.core.services.database.config

data class DatabaseConfig(
    val type: String,
    val multiServer: Boolean,
    val collections: CollectionsConfig,
    val mongo: MongoConfig,
    val mysql: MysqlConfig,
    val file: FileConfig
)

data class MongoConfig(
    val uri: String,
    val database: String
)

data class MysqlConfig(
    val url: String,
    val user: String,
    val password: String
)

data class FileConfig(
    val path: String
)

data class CollectionsConfig(
    val global: String,
    val server: String
)