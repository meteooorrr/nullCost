package com.nullcost.core.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.nullcost.core.database.entity.TagEntity
import com.nullcost.core.database.entity.TransactionTagCrossRef
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions")
interface TagDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: TagEntity): Long

    @Update
    suspend fun update(entity: TagEntity): Int

    @Query("SELECT * FROM tags WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): TagEntity?

    @Query("SELECT * FROM tags WHERE archived = 0 ORDER BY sortOrder ASC, id ASC")
    fun observeActive(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY archived ASC, sortOrder ASC, id ASC")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags ORDER BY archived ASC, sortOrder ASC, id ASC")
    suspend fun getAll(): List<TagEntity>

    @Query("UPDATE tags SET archived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean): Int

    @Query("UPDATE tags SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun updateSortOrder(id: Long, sortOrder: Int): Int

    @Transaction
    suspend fun updateSortOrders(orderedIds: List<Long>) {
        orderedIds.forEachIndexed { index, id ->
            updateSortOrder(id = id, sortOrder = index)
        }
    }

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTransactionTags(refs: List<TransactionTagCrossRef>)

    @Query("DELETE FROM transaction_tags WHERE transactionId = :transactionId")
    suspend fun clearTransactionTags(transactionId: Long): Int

    @Transaction
    suspend fun replaceTransactionTags(transactionId: Long, tagIds: List<Long>) {
        clearTransactionTags(transactionId)
        if (tagIds.isNotEmpty()) {
            insertTransactionTags(
                tagIds.distinct().map { tagId ->
                    TransactionTagCrossRef(transactionId = transactionId, tagId = tagId)
                },
            )
        }
    }

    @Query("SELECT tagId FROM transaction_tags WHERE transactionId = :transactionId ORDER BY tagId ASC")
    suspend fun getTagIdsForTransaction(transactionId: Long): List<Long>

    @Query(
        """
        SELECT * FROM transaction_tags
        WHERE transactionId IN (:transactionIds)
        ORDER BY transactionId ASC, tagId ASC
        """,
    )
    suspend fun getTransactionTagsForTransactions(transactionIds: List<Long>): List<TransactionTagCrossRef>

    @Query("SELECT * FROM transaction_tags ORDER BY transactionId ASC, tagId ASC")
    suspend fun getAllTransactionTags(): List<TransactionTagCrossRef>

    @Query("SELECT COUNT(*) FROM transaction_tags WHERE tagId = :tagId")
    suspend fun countTransactionsForTag(tagId: Long): Int

    @Query("DELETE FROM transaction_tags WHERE tagId = :tagId")
    suspend fun clearTagAssociations(tagId: Long): Int

    /**
     * Permanently deletes a single tag that is ALREADY archived.
     * MUST only be invoked after explicit user confirmation and clearing tag associations.
     */
    @Query("DELETE FROM tags WHERE id = :id AND archived = 1")
    suspend fun purgeArchivedById(id: Long): Int

    /**
     * Atomically verifies the tag is archived, detaches any transaction-tag links, and
     * permanently deletes the tag without touching historical transactions.
     * MUST only be invoked after explicit user confirmation.
     */
    @Transaction
    suspend fun purgeArchivedTagAtomically(id: Long): Int {
        val existing = getById(id) ?: return 0
        if (!existing.archived) return 0
        clearTagAssociations(id)
        return purgeArchivedById(id)
    }
}
