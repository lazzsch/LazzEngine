repositories {
    maven("https://jitpack.io") { name = "shopgui+, vault" }
    maven("https://repo.rosewooddev.io/repository/public/") { name = "RoseStacker" }
}

dependencies {

    compileOnly("com.github.MilkBowl:VaultAPI:1.7") {
        exclude(group = "org.bukkit", module = "bukkit")
    }

    compileOnly("com.github.brcdev-minecraft:shopgui-api:3.2.0") {
        exclude(group = "org.spigotmc", module = "spigot-api")
    }

    compileOnly("dev.rosewood:rosestacker:1.5.39")

}