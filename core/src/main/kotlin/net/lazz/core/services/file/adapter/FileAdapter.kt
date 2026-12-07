package net.lazz.core.services.file.adapter

import java.io.File

interface FileAdapter<T> {

    fun load(file: File)

    fun save(file: File)

    fun get(): T
}