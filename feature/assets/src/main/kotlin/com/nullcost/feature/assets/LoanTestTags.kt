package com.nullcost.feature.assets

const val LOAN_ADD_FAB_TAG: String = "loan_add_fab"
const val LOAN_SUMMARY_CARD_TAG: String = "loan_summary_card"
const val LOAN_SUMMARY_LEND_VALUE_TAG: String = "loan_summary_lend_value"
const val LOAN_SUMMARY_BORROW_VALUE_TAG: String = "loan_summary_borrow_value"
const val LOAN_FILTER_ROW_TAG: String = "loan_filter_row"
const val LOAN_FILTER_ALL_TAG: String = "loan_filter_all"
const val LOAN_FILTER_LEND_TAG: String = "loan_filter_lend"
const val LOAN_FILTER_BORROW_TAG: String = "loan_filter_borrow"
const val LOAN_LEND_SECTION_HEADER_TAG: String = "loan_lend_section_header"
const val LOAN_BORROW_SECTION_HEADER_TAG: String = "loan_borrow_section_header"
const val LOAN_SETTLED_TOGGLE_TAG: String = "loan_settled_toggle"
const val LOAN_DELETED_TOGGLE_TAG: String = "loan_deleted_toggle"

const val LOAN_EDITOR_DIALOG_TAG: String = "loan_editor_dialog"
const val LOAN_EDITOR_DIRECTION_LEND_TAG: String = "loan_editor_direction_lend"
const val LOAN_EDITOR_DIRECTION_BORROW_TAG: String = "loan_editor_direction_borrow"
const val LOAN_EDITOR_COUNTERPARTY_INPUT_TAG: String = "loan_editor_counterparty_input"
const val LOAN_EDITOR_PRINCIPAL_INPUT_TAG: String = "loan_editor_principal_input"
const val LOAN_EDITOR_READONLY_PRINCIPAL_TAG: String = "loan_editor_readonly_principal"
const val LOAN_EDITOR_OCCURRED_DATE_DISPLAY_TAG: String = "loan_editor_occurred_date_display"
const val LOAN_EDITOR_PICK_OCCURRED_DATE_TAG: String = "loan_editor_pick_occurred_date"
const val LOAN_EDITOR_DUE_DATE_DISPLAY_TAG: String = "loan_editor_due_date_display"
const val LOAN_EDITOR_PICK_DUE_DATE_TAG: String = "loan_editor_pick_due_date"
const val LOAN_EDITOR_CLEAR_DUE_DATE_TAG: String = "loan_editor_clear_due_date"
const val LOAN_EDITOR_ACCOUNT_NONE_TAG: String = "loan_editor_account_none"
const val LOAN_EDITOR_ACCOUNT_HINT_TAG: String = "loan_editor_account_hint"
const val LOAN_EDITOR_NOTE_INPUT_TAG: String = "loan_editor_note_input"
const val LOAN_EDITOR_SAVE_BUTTON_TAG: String = "loan_editor_save_button"
const val LOAN_EDITOR_CANCEL_BUTTON_TAG: String = "loan_editor_cancel_button"

const val LOAN_REPAYMENT_DIALOG_TAG: String = "loan_repayment_dialog"
const val LOAN_REPAYMENT_REMAINING_TAG: String = "loan_repayment_remaining"
const val LOAN_REPAYMENT_SETTLE_FULL_TOGGLE_TAG: String = "loan_repayment_settle_full_toggle"
const val LOAN_REPAYMENT_AMOUNT_INPUT_TAG: String = "loan_repayment_amount_input"
const val LOAN_REPAYMENT_DATE_DISPLAY_TAG: String = "loan_repayment_date_display"
const val LOAN_REPAYMENT_PICK_DATE_TAG: String = "loan_repayment_pick_date"
const val LOAN_REPAYMENT_ACCOUNT_NONE_TAG: String = "loan_repayment_account_none"
const val LOAN_REPAYMENT_ACCOUNT_HINT_TAG: String = "loan_repayment_account_hint"
const val LOAN_REPAYMENT_NOTE_INPUT_TAG: String = "loan_repayment_note_input"
const val LOAN_REPAYMENT_SAVE_BUTTON_TAG: String = "loan_repayment_save_button"
const val LOAN_REPAYMENT_CANCEL_BUTTON_TAG: String = "loan_repayment_cancel_button"

const val LOAN_DETAIL_DIALOG_TAG: String = "loan_detail_dialog"
const val LOAN_DETAIL_PRINCIPAL_TAG: String = "loan_detail_principal"
const val LOAN_DETAIL_REPAID_TAG: String = "loan_detail_repaid"
const val LOAN_DETAIL_REMAINING_TAG: String = "loan_detail_remaining"
const val LOAN_DETAIL_REPAY_BUTTON_TAG: String = "loan_detail_repay_button"
const val LOAN_DETAIL_CLOSE_BUTTON_TAG: String = "loan_detail_close_button"

const val LOAN_DATE_PICKER_DIALOG_TAG: String = "loan_date_picker_dialog"
const val LOAN_DATE_PICKER_CONFIRM_TAG: String = "loan_date_picker_confirm"
const val LOAN_DATE_PICKER_CANCEL_TAG: String = "loan_date_picker_cancel"

fun loanCardTag(loanId: Long): String = "loan_card_$loanId"

fun loanDirectionBadgeTag(loanId: Long): String = "loan_direction_badge_$loanId"

fun loanStatusBadgeTag(loanId: Long): String = "loan_status_badge_$loanId"

fun loanRemainingTag(loanId: Long): String = "loan_remaining_$loanId"

fun loanAmountsTag(loanId: Long): String = "loan_amounts_$loanId"

fun loanProgressPercentTag(loanId: Long): String = "loan_progress_percent_$loanId"

fun loanProgressBarTag(loanId: Long): String = "loan_progress_bar_$loanId"

fun loanRepayButtonTag(loanId: Long): String = "loan_repay_button_$loanId"

fun loanDetailButtonTag(loanId: Long): String = "loan_detail_button_$loanId"

fun loanEditButtonTag(loanId: Long): String = "loan_edit_button_$loanId"

fun loanDeleteButtonTag(loanId: Long): String = "loan_delete_button_$loanId"

fun loanRestoreButtonTag(loanId: Long): String = "loan_restore_button_$loanId"

fun loanEditorAccountRowTag(accountId: Long): String = "loan_editor_account_$accountId"

fun loanEditorAccountBalanceTag(accountId: Long): String = "loan_editor_account_balance_$accountId"

fun loanRepaymentAccountRowTag(accountId: Long): String = "loan_repayment_account_$accountId"

fun loanRepaymentAccountBalanceTag(accountId: Long): String = "loan_repayment_account_balance_$accountId"

fun loanDetailRepaymentRowTag(repaymentId: Long): String = "loan_detail_repayment_$repaymentId"

fun loanDetailRepaymentAmountTag(repaymentId: Long): String = "loan_detail_repayment_amount_$repaymentId"

fun loanDeletedAmountsTag(loanId: Long): String = "loan_deleted_amounts_$loanId"
