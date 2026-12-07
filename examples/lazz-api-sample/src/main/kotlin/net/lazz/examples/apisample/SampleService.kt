package net.lazz.examples.apisample

import net.lazz.api.service.ModuleApiProvider
import net.lazz.api.service.annotation.ModuleAPI
import net.lazz.examples.apisample.api.SampleApi

@ModuleAPI("lazzapisample")
class SampleService : SampleApi, ModuleApiProvider<SampleApi> {
    override val apiKey = SampleApi.KEY
    override fun value(): String = "api-sample-ok"
}
