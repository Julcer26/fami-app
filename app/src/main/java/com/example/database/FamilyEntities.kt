package com.example.database

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import com.google.firebase.database.PropertyName

@Immutable
data class TransactionItem(
    val name: String = "",
    val amount: Double = 0.0,
    val category: String = ""
)

@Immutable
data class HouseholdConfig(
    val countryCode: String = "VE",
    val primaryCurrency: String = "VES",
    val secondaryCurrency: String = "USD"
)

@Stable
data class Transaction(
    var id: String = "",
    val amount: Double = 0.0,
    val category: String = "",
    val description: String = "",
    val date: Long = 0L,
    val registeredBy: String = "",
    val registeredByUid: String = "",
    @get:PropertyName("isRecurring") @set:PropertyName("isRecurring")
    var isRecurring: Boolean = false,
    val currency: String = "USD",
    val originalAmount: Double = 0.0,
    val bcvRateUsed: Double = 1.0,
    @get:PropertyName("isIncome") @set:PropertyName("isIncome")
    var isIncome: Boolean = false,
    val receiptUrl: String = "",
    val balanceDate: Long = 0L,
    val items: List<TransactionItem> = emptyList(),
    val walletId: String = "",
    val targetWalletId: String = "",
    @get:PropertyName("isTransfer") @set:PropertyName("isTransfer")
    var isTransfer: Boolean = false
)

@Stable
data class CategoryDetail(
    var categoryName: String = "",
    val limitAmount: Double = 0.0,
    val colorHex: String = "",
    var iconEmoji: String = "",
    var limitsPerMonth: Map<String, Double> = emptyMap()
)

@Stable
data class Chore(
    var id: String = "",
    val title: String = "",
    val assignedTo: String = "",
    val assignedToUid: String = "",
    @get:PropertyName("isCompleted") @set:PropertyName("isCompleted")
    var isCompleted: Boolean = false,
    val createdDate: Long = 0L,
    val completedDate: Long? = null,
    val createdBy: String = "",
    val createdByUid: String = "",
    val description: String = "",
    val priority: String = "Medio",
    val category: String = "General",
    @get:PropertyName("isPrivate") @set:PropertyName("isPrivate")
    var isPrivate: Boolean = false
)

@Stable
data class ShoppingItem(
    var id: String = "",
    val name: String = "",
    @get:PropertyName("isBought") @set:PropertyName("isBought")
    var isBought: Boolean = false,
    val quantity: String = "1",
    val addedBy: String = "",
    val addedByUid: String = "",
    val dateAdded: Long = 0L,
    @get:PropertyName("isPrivate") @set:PropertyName("isPrivate")
    var isPrivate: Boolean = false,
    val listName: String = "General"
)

@Stable
data class ActivityLog(
    var id: String = "",
    val timestamp: Long = 0L,
    val tag: String = "",
    val message: String = "",
    val user: String = ""
)

@Stable
data class UserProfile(
    var name: String = "",
    val colorHex: String = "",
    val avatarId: String = "",
    val role: String = "",
    val uid: String = ""
)

@Stable
data class Wallet(
    var id: String = "",
    val name: String = "",
    val currency: String = "USD",
    val balance: Double = 0.0,
    @get:PropertyName("isLocal") @set:PropertyName("isLocal")
    var isLocal: Boolean = true,
    val ownerName: String = "",
    val ownerUid: String = ""
)

@Stable
data class AppSetting(
    var key: String = "",
    val value: String = ""
)

@Stable
data class Goal(
    var id: String = "",
    val title: String = "",
    val targetAmount: Double? = null,
    val savedAmount: Double = 0.0,
    val currency: String = "",
    val createdBy: String = "",
    val createdByUid: String = "",
    val createdDate: Long = 0L,
    @get:PropertyName("isCompleted") @set:PropertyName("isCompleted")
    var isCompleted: Boolean = false,
    @get:PropertyName("isPrivate") @set:PropertyName("isPrivate")
    var isPrivate: Boolean = false
)

@Stable
data class NoteCheckItem(
    val text: String = "",
    @get:PropertyName("isDone") @set:PropertyName("isDone")
    var isDone: Boolean = false
)

@Stable
data class Note(
    var id: String = "",
    val title: String = "",
    val content: String = "",
    val createdBy: String = "",
    val createdByUid: String = "",
    val createdDate: Long = 0L,
    @get:PropertyName("isCompleted") @set:PropertyName("isCompleted")
    var isCompleted: Boolean = false,
    @get:PropertyName("isPrivate") @set:PropertyName("isPrivate")
    var isPrivate: Boolean = true,
    val colorKey: String = "yellow",
    val category: String = "General",
    @get:PropertyName("isPinned") @set:PropertyName("isPinned")
    var isPinned: Boolean = false,
    val updatedDate: Long = 0L,
    val checklist: List<NoteCheckItem> = emptyList()
)

@Stable
data class RecurringPayment(
    var id: String = "",
    val name: String = "",
    val defaultAmount: Double = 0.0,
    val currency: String = "USD",
    val category: String = "Servicios",
    val dueDay: Int = 5,
    val iconEmoji: String = "⚡",
    val createdBy: String = "",
    val createdByUid: String = "",
    val paidMonths: Map<String, Boolean> = emptyMap(),
    val paidTransactionIds: Map<String, String> = emptyMap()
)
