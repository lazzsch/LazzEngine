package net.lazz.examples.apisample.api

import net.lazz.api.service.moduleApiKey

interface SampleApi {
    fun value(): String

    companion object {
        val KEY = moduleApiKey<SampleApi>("lazzapisample")
    }
}
