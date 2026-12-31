package com.wh.reader.data.repository

import com.wh.reader.data.database.ShelfDao

class ShelfRepository(private val dao: ShelfDao) {
    val shelves = dao.observe()

    suspend fun rename(id: Long, name: String) {
        require(name.isNotBlank())
        check(dao.rename(id, name.trim()) == 1)
    }

    suspend fun remove(id: Long) = dao.delete(id)

    suspend fun assign(
        bookIds: Set<Long>,
        changes: Map<Long, Boolean>,
        newShelf: String? = null,
    ): Long? {
        require(newShelf == null || newShelf.isNotBlank())
        return dao.assign(bookIds, changes, newShelf?.trim())
    }
}
