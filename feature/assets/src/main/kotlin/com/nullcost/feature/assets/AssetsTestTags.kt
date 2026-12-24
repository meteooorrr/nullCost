package com.nullcost.feature.assets

import com.nullcost.core.model.AccountType

const val ASSETS_SCREEN_TAG: String = "assets_screen"
const val ASSETS_LIST_TAG: String = "assets_list"
const val ASSETS_ADD_FAB_TAG: String = "assets_add_fab"
const val ASSETS_ASSET_GROUP_HEADER_TAG: String = "assets_asset_group_header"
const val ASSETS_ASSET_GROUP_TOTAL_TAG: String = "assets_asset_group_total"
const val ASSETS_LIABILITY_GROUP_HEADER_TAG: String = "assets_liability_group_header"
const val ASSETS_LIABILITY_GROUP_TOTAL_TAG: String = "assets_liability_group_total"
const val ASSETS_ARCHIVED_TOGGLE_TAG: String = "assets_archived_toggle"

const val ACCOUNT_EDITOR_DIALOG_TAG: String = "account_editor_dialog"
const val ACCOUNT_EDITOR_NAME_INPUT_TAG: String = "account_editor_name_input"
const val ACCOUNT_EDITOR_BALANCE_INPUT_TAG: String = "account_editor_balance_input"
const val ACCOUNT_EDITOR_BALANCE_SIGN_POSITIVE_TAG: String = "account_editor_balance_sign_positive"
const val ACCOUNT_EDITOR_BALANCE_SIGN_NEGATIVE_TAG: String = "account_editor_balance_sign_negative"
const val ACCOUNT_EDITOR_READONLY_BALANCE_TAG: String = "account_editor_readonly_balance"
const val ACCOUNT_EDITOR_READONLY_BALANCE_LABEL_TAG: String = "account_editor_readonly_balance_label"
const val ACCOUNT_EDITOR_CREDIT_LIMIT_INPUT_TAG: String = "account_editor_credit_limit_input"
const val ACCOUNT_EDITOR_CREDIT_LIMIT_MASKED_TAG: String = "account_editor_credit_limit_masked"
const val ACCOUNT_EDITOR_BILLING_DAY_INPUT_TAG: String = "account_editor_billing_day_input"
const val ACCOUNT_EDITOR_DUE_DAY_INPUT_TAG: String = "account_editor_due_day_input"
const val ACCOUNT_EDITOR_INCLUDE_NET_WORTH_SWITCH_TAG: String = "account_editor_include_net_worth_switch"
const val ACCOUNT_EDITOR_NOTE_INPUT_TAG: String = "account_editor_note_input"
const val ACCOUNT_EDITOR_SAVE_BUTTON_TAG: String = "account_editor_save_button"
const val ACCOUNT_EDITOR_CANCEL_BUTTON_TAG: String = "account_editor_cancel_button"

fun assetAccountCardTag(accountId: Long): String = "asset_account_card_$accountId"

fun assetAccountBalanceTag(accountId: Long): String = "asset_account_balance_$accountId"

fun assetAccountEditButtonTag(accountId: Long): String = "asset_account_edit_$accountId"

fun assetAccountArchiveButtonTag(accountId: Long): String = "asset_account_archive_$accountId"

fun assetAccountRestoreButtonTag(accountId: Long): String = "asset_account_restore_$accountId"

fun assetAccountLimitTag(accountId: Long): String = "asset_account_limit_$accountId"

fun assetAccountAvailableCreditTag(accountId: Long): String = "asset_account_available_credit_$accountId"

fun assetAccountBillingDayTag(accountId: Long): String = "asset_account_billing_day_$accountId"

fun assetAccountDueDayTag(accountId: Long): String = "asset_account_due_day_$accountId"

fun accountTypeChipTag(type: AccountType): String = "account_type_chip_${type.name.lowercase()}"

fun accountColorSwatchTag(index: Int): String = "account_color_swatch_$index"
