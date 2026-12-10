package net.lazz.integration.rc3

import net.lazz.api.LazzEngine
import net.lazz.api.command.ModuleCommand
import net.lazz.api.module.AbstractModule
import net.lazz.api.module.ModuleContext

/**
 * Consumer compiled only against the RC.3 lazzengine-api.jar. It must load and run
 * unchanged on the RC.4 Core, proving additive API compatibility.
 */
class Rc3ConsumerModule(
    private val lazzEngine: LazzEngine,
    context: ModuleContext
) : AbstractModule("lazzrc3", context) {

    override fun onEnable() {
        context.logger.info("RC3 consumer enabled engine=${lazzEngine.plugin.name} module=${context.moduleId}")
        registerCommands(ModuleCommand { registry ->
            registry.command("lazzrc3") {
                permission = "lazzrc3.use"
                executesCtx { ctx ->
                    ctx.sender.sendMessage(
                        "RC3-CONSUMER ok engine=${lazzEngine.plugin.name} module=${context.moduleId}"
                    )
                }
            }
        })
    }
}
