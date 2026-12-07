package net.lazz.core.services.geo

import com.maxmind.geoip2.DatabaseReader
import net.lazz.core.Core
import net.lazz.core.annotation.OnEnable
import net.lazz.core.annotation.Service
import net.lazz.core.services.log.ServiceLogger
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.InetAddress

@Service
class GeoIPService(private val plugin: Core) : net.lazz.api.service.GeoIPServiceApi {

    private lateinit var dbReader: DatabaseReader

    private val logger = ServiceLogger(plugin.logService, "GeoIPService")

    @OnEnable
    fun onEnable() {
        logger.info("========== GEOIP INIT ==========")

        try {
            logger.info("Copying GeoLite2 database...")
            copyGeoLiteDB()
            logger.info("Database verified.")

            val dbFile = File(plugin.dataFolder, "GeoLite2-Country.mmdb")

            logger.debug("Path: ${dbFile.absolutePath}")

            if (!dbFile.exists()) {
                logger.error("GeoLite2-Country.mmdb file not found!")
                return
            }

            logger.info("Initializing DatabaseReader...")

            dbReader = DatabaseReader.Builder(dbFile).build()

            logger.info("DatabaseReader loaded successfully.")
            logger.info("GeoIP system ready.")
            logger.info("================================")

        } catch (ex: Exception) {
            logger.error("Error initializing GeoIP: ${ex.message}")
            ex.printStackTrace()
        }
    }

    private fun copyGeoLiteDB() {
        val dbFile = File(plugin.dataFolder, "GeoLite2-Country.mmdb")

        if (!dbFile.exists()) {
            plugin.dataFolder.mkdirs()

            val inputStream: InputStream? =
                plugin.javaClass.classLoader.getResourceAsStream("GeoLite2-Country.mmdb")

            if (inputStream == null) {
                logger.error("GeoLite2-Country.mmdb not found in resources!")
                return
            }

            FileOutputStream(dbFile).use { output ->
                inputStream.copyTo(output)
            }

            logger.info("GeoLite2 database copied to plugin folder.")
        }
    }

    override fun getLanguageByIP(ip: String, default: String): String {
        return try {
            val inetAddress = InetAddress.getByName(ip)
            val response = dbReader.country(inetAddress)
            val countryCode = response.country.isoCode

            mapCountryToLanguage(countryCode, default).lowercase()

        } catch (e: Exception) {
            logger.debug("Failed to resolve IP $ip: ${e.message}")
            default
        }
    }

    private fun mapCountryToLanguage(countryCode: String?, default: String): String {
        return when (countryCode?.uppercase()) {
            "BR", "PT" -> "pt_br"
            "US", "GB", "CA", "AU" -> "en_us"
            "ES", "MX" -> "es_es"
            "FR", "BE", "CH" -> "fr_fr"
            "DE", "AT", "CH" -> "de_de"
            "IT" -> "it_it"
            "RU" -> "ru_ru"
            "CN", "SG" -> "zh_cn"
            else -> default
        }
    }
}