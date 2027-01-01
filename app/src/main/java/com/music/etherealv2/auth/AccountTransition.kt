package com.music.etherealv2.auth

data class AccountTransition(
    val from: String?,
    val to: String,
    val startedAt: Long,
)

object AccountTransitionRules {

    fun isComplete(transition: AccountTransition?, activeAccountId: String?): Boolean =
        transition == null || (transition.to == activeAccountId && transition.to.isNotBlank())

    fun shouldClear(transition: AccountTransition?, activeAccountId: String?): Boolean =
        transition != null && transition.to == activeAccountId

    fun isRecoverable(transition: AccountTransition?, availableAccountIds: Set<String>): Boolean =
        transition != null && transition.to in availableAccountIds

    fun rollbackTarget(transition: AccountTransition?, availableAccountIds: Set<String>): String? =
        if (transition != null && transition.to !in availableAccountIds) transition.from else null
}
