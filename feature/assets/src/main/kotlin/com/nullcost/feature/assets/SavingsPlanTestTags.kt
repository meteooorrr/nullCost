package com.nullcost.feature.assets

const val SAVINGS_PLAN_ADD_FAB_TAG: String = "savings_plan_add_fab"
const val SAVINGS_PLAN_OVERVIEW_BANNER_TAG: String = "savings_plan_overview_banner"
const val SAVINGS_PLAN_ARCHIVED_TOGGLE_TAG: String = "savings_plan_archived_toggle"

const val SAVINGS_PLAN_EDITOR_DIALOG_TAG: String = "savings_plan_editor_dialog"
const val SAVINGS_PLAN_EDITOR_NAME_INPUT_TAG: String = "savings_plan_editor_name_input"
const val SAVINGS_PLAN_EDITOR_TARGET_INPUT_TAG: String = "savings_plan_editor_target_input"
const val SAVINGS_PLAN_EDITOR_TARGET_MASKED_TAG: String = "savings_plan_editor_target_masked"
const val SAVINGS_PLAN_EDITOR_DATE_DISPLAY_TAG: String = "savings_plan_editor_date_display"
const val SAVINGS_PLAN_EDITOR_PICK_DATE_BUTTON_TAG: String = "savings_plan_editor_pick_date_button"
const val SAVINGS_PLAN_EDITOR_CLEAR_DATE_BUTTON_TAG: String = "savings_plan_editor_clear_date_button"
const val SAVINGS_PLAN_EDITOR_PRESET_3M_TAG: String = "savings_plan_editor_preset_3m"
const val SAVINGS_PLAN_EDITOR_PRESET_6M_TAG: String = "savings_plan_editor_preset_6m"
const val SAVINGS_PLAN_EDITOR_PRESET_1Y_TAG: String = "savings_plan_editor_preset_1y"
const val SAVINGS_PLAN_EDITOR_NOTE_INPUT_TAG: String = "savings_plan_editor_note_input"
const val SAVINGS_PLAN_EDITOR_SAVE_BUTTON_TAG: String = "savings_plan_editor_save_button"
const val SAVINGS_PLAN_EDITOR_CANCEL_BUTTON_TAG: String = "savings_plan_editor_cancel_button"

const val SAVINGS_PLAN_DATE_PICKER_DIALOG_TAG: String = "savings_plan_date_picker_dialog"
const val SAVINGS_PLAN_DATE_PICKER_CONFIRM_TAG: String = "savings_plan_date_picker_confirm"
const val SAVINGS_PLAN_DATE_PICKER_CANCEL_TAG: String = "savings_plan_date_picker_cancel"

fun savingsPlanCardTag(planId: Long): String = "savings_plan_card_$planId"

fun savingsPlanStatusBadgeTag(planId: Long): String = "savings_plan_status_$planId"

fun savingsPlanAmountsTag(planId: Long): String = "savings_plan_amounts_$planId"

fun savingsPlanProgressPercentTag(planId: Long): String = "savings_plan_progress_percent_$planId"

fun savingsPlanProgressBarTag(planId: Long): String = "savings_plan_progress_bar_$planId"

fun savingsPlanRemainingTag(planId: Long): String = "savings_plan_remaining_$planId"

fun savingsPlanGapTag(planId: Long): String = "savings_plan_gap_$planId"

fun savingsPlanLinkedAccountsTag(planId: Long): String = "savings_plan_linked_accounts_$planId"

fun savingsPlanEditButtonTag(planId: Long): String = "savings_plan_edit_$planId"

fun savingsPlanArchiveButtonTag(planId: Long): String = "savings_plan_archive_$planId"

fun savingsPlanRestoreButtonTag(planId: Long): String = "savings_plan_restore_$planId"

fun savingsPlanEditorAccountRowTag(accountId: Long): String = "savings_plan_editor_account_$accountId"

fun savingsPlanEditorAccountBalanceTag(accountId: Long): String =
    "savings_plan_editor_account_balance_$accountId"
