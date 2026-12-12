#!/usr/bin/env python3
"""Static Compose wiring contracts; these do not execute Android UI or send messages."""
from pathlib import Path
import re
import sys
import unittest

sys.dont_write_bytecode = True
ROOT = Path(__file__).resolve().parents[3]
UI = ROOT / 'app/src/main/java/dev/yoo/ui/miuix'
PAGES = (UI / 'MiuixSettingsPagePages.kt').read_text(encoding='utf-8')
SECTIONS = (UI / 'MiuixSettingsPageSections.kt').read_text(encoding='utf-8')
VOICE = (UI / 'VoiceForwardMiuixDialog.kt').read_text(encoding='utf-8')
REPOSITORY = (ROOT / 'app/src/main/java/dev/yoo/hooks/items/selectedmessages/SelectedMessageContactRepository.kt').read_text(encoding='utf-8')
FIXTURE = (Path(__file__).parent / 'VoiceForwardFixture.kt').read_text(encoding='utf-8')


def masked(source):
    token = r'"""[\s\S]*?"""|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|//[^\n]*|/\*[\s\S]*?\*/'
    return re.sub(token, lambda match: ' ' * len(match.group()), source)


def block(source, marker, opening='{', closing='}'):
    start = source.index(marker)
    clean = masked(source)
    start = clean.index(opening, start + len(marker))
    depth = 0
    for index in range(start, len(clean)):
        if clean[index] == opening:
            depth += 1
        elif clean[index] == closing:
            depth -= 1
            if depth == 0:
                return source[start + 1:index]
    raise AssertionError(f'Unclosed source block: {marker}')


def branch(source, enum, name):
    marker = f'{enum}.{name} ->'
    start = source.index(marker) + len(marker)
    remaining = source[start:]
    end = re.search(r'\n\s*' + re.escape(enum) + r'\.\w+\s*->', remaining)
    return remaining[:end.start()] if end else remaining


class CustomerServicePickerSourceContracts(unittest.TestCase):
    def test_all_chats_is_the_only_new_loading_scope(self):
        modes = block(PAGES, 'internal enum class ContactPickerMode')
        self.assertEqual(re.findall(r'\b[A-Z][A-Z_]*\b', modes), ['FRIENDS', 'GROUPS', 'BOTH', 'ALL_CHATS'])
        load = block(PAGES, 'internal fun loadContacts(')
        all_chats = block(load, 'if (mode == ContactPickerMode.ALL_CHATS)')
        self.assertEqual(load.count('api.getPickerCustomerServiceContacts()'), 1)
        self.assertIn('api.getPickerCustomerServiceContacts()', all_chats)
        self.assertIn('rows += runCatching', all_chats)
        self.assertIn('HLog.e(', all_chats)
        self.assertIn('.getOrDefault(emptyList())', all_chats)
        self.assertNotIn('rows.clear(', all_chats)
        self.assertIn('rows.distinctBy { it.id }.sortedWith(', load)
        self.assertIn('main.post { callback(sorted, null) }', load)

    def test_qq_music_reuses_full_picker_and_saves_only_selected_real_ids(self):
        route = block(SECTIONS, 'internal fun QQMusicOrderMiuixPage(')
        request = block(route, 'ContactPickerRequest', '(', ')')
        self.assertIn('mode = ContactPickerMode.ALL_CHATS', request)
        self.assertIn('enableLabels = true', request)
        self.assertIn('existingValue = allowedTalkers.joinToString("|")', request)
        self.assertIn('ContactPickerPage(', route)
        self.assertIn('allowedTalkers = picked.map { it.id }.filter { it.isNotBlank() }.toSet()', route)
        self.assertIn('settings.saveAllowedTalkers(allowedTalkers)', route)
        self.assertNotIn('ContactPickerMode.BOTH', route)

    def test_customer_is_independent_from_friend_official_and_label_filters(self):
        picker = block(PAGES, 'internal fun ContactPickerPage(')
        classifier = 'CustomerServiceContactContract.isCustomerService(it.id)'
        for name in ('FRIENDS', 'OFFICIALS', 'LABELS'):
            with self.subTest(name=name):
                self.assertIn('!' + classifier, branch(picker, 'ContactPickerFilter', name))
        self.assertIn(classifier, branch(picker, 'ContactPickerFilter', 'CUSTOMER_SERVICE'))
        self.assertIn('true', branch(picker, 'ContactPickerFilter', 'ALL'))
        label_scopes = block(picker, 'val contactLabelScopes = remember(contacts)')
        self.assertIn('!' + classifier, label_scopes)
        self.assertIn('enableCustomerService = request.mode == ContactPickerMode.ALL_CHATS', picker)

    def test_six_chips_use_existing_style_in_two_rows_without_changing_smaller_sets(self):
        header = block(PAGES, 'internal fun ContactFilterRow', '(', ')')
        self.assertIn('enableCustomerService: Boolean = false', header)
        filters = block(PAGES, 'internal fun ContactFilterRow(')
        self.assertIn('if (enableCustomerService) add(ContactPickerFilter.CUSTOMER_SERVICE)', filters)
        self.assertIn('if (items.size > 5) items.chunked(3) else listOf(items)', filters)
        self.assertIn('Column(', filters)
        self.assertIn('rows.forEach', filters)
        self.assertIn('ContactFilterChip(', filters)
        self.assertIn('CUSTOMER_SERVICE("客服", "客服消息")', PAGES)

    def test_saved_selection_pinning_full_save_and_visible_select_all_are_preserved(self):
        picker = block(PAGES, 'internal fun ContactPickerPage(')
        self.assertIn('val initialSelectedIds = remember(request) { parseIds(request.existingValue) }', picker)
        visible = block(picker, 'val visibleContacts = remember(')
        self.assertIn('.selectedFirst { initialSelectedIds.contains(it.id) }', visible)
        self.assertNotRegex(visible, r'\bselectedIds\b')
        self.assertIn('val picked = contacts.filter { selectedIds.contains(it.id) }', picker)
        self.assertIn('onConfirm(picked)', picker)
        self.assertIn('selectedIds - bottomVisibleIds', picker)
        self.assertIn('selectedIds + bottomVisibleIds', picker)
        self.assertIn('visibleContacts.mapTo(linkedSetOf()) { it.id }', picker)
        self.assertIn('items(items = visibleContacts, key = { it.id })', picker)

    def test_real_search_avatar_and_option_mapping_keep_the_same_inputs(self):
        search = block(PAGES, 'internal fun ContactOption.matchesSearch(')
        for required in ('label.lowercase(Locale.US)', 'id.lowercase(Locale.US)', 'labels.any', 'searchAliases.any'):
            self.assertIn(required, search)
        avatar = block(PAGES, 'internal fun ContactAvatar(')
        self.assertIn('loadAvatarBitmap(option.id, option.avatarUrl, option.avatarBackupUrl)', avatar)
        mapping = block(PAGES, 'internal fun WeChatContact?.toOption(')
        for required in ('id = wxId', 'label = pickerDisplayName(group)', 'avatarUrl = avatarUrl',
                         'avatarBackupUrl = avatarBackupUrl', 'listOf(remarkName, nickname, customWxId)'):
            self.assertIn(required, mapping)

    def test_preserved_task_picker_reuses_customer_filter_without_removed_group_page(self):
        self.assertNotIn('internal fun ConversationGroupConversationPickerPage(', SECTIONS)
        self.assertNotIn('internal fun loadConversationGroupOptions(', SECTIONS)
        picker = block(PAGES, 'internal fun ContactPickerPage(')
        self.assertIn('CustomerServiceContactContract.isCustomerService(it.id)',
                      branch(picker, 'ContactPickerFilter', 'CUSTOMER_SERVICE'))
        task_route = block(SECTIONS, 'internal fun ScheduledTaskMiuixPage(')
        self.assertIn('ContactPickerPage(', task_route)
        self.assertIn('mode = if (official) ContactPickerMode.FRIENDS else ContactPickerMode.ALL_CHATS', task_route)
        self.assertIn('multiSelect = true', task_route)
        self.assertIn('existingValue = formatIds(draft.targetIds)', task_route)
        self.assertIn('draft = draft.copy(targetIds = selected.map { it.id })', task_route)

    def test_voice_dialog_classification_search_and_full_selection_stay_connected(self):
        picker = block(VOICE, 'fun showContacts(')
        classifier = 'CustomerServiceContactContract.isCustomerService(contact.id)'
        for name in ('FRIENDS', 'OFFICIALS', 'LABELS'):
            self.assertIn('!' + classifier, branch(picker, 'ContactFilter', name))
        self.assertIn(classifier, branch(picker, 'ContactFilter', 'CUSTOMER_SERVICE'))
        self.assertIn('if (contacts.any { CustomerServiceContactContract.isCustomerService(it.id) })', picker)
        self.assertIn('typeMatched && contact.matchesSearch(lower)', picker)
        self.assertIn('val selected = contacts.filter { selectedIds.contains(it.id) }', picker)
        self.assertIn('selectedIds - visibleIds', picker)
        self.assertIn('selectedIds + visibleIds', picker)
        self.assertIn('LazyRow(', block(VOICE, 'private fun ContactFilterRow('))
        self.assertIn('searchAliases.any', block(VOICE, 'fun matchesSearch('))

    def test_constructor_boundaries_and_classifier_are_not_reinvented_in_ui(self):
        actual = block(VOICE, 'data class ContactItem', '(', ')')
        fixture = block(FIXTURE, 'data class ContactItem', '(', ')')
        fields = lambda text: re.findall(r'\bval\s+(\w+)\s*:', text)
        expected = ['id', 'label', 'group', 'avatarUrl', 'avatarBackupUrl', 'labels', 'official', 'searchAliases']
        self.assertEqual(fields(actual), expected)
        self.assertEqual(fields(fixture), expected)
        option = block(PAGES, 'internal data class ContactOption', '(', ')')
        self.assertEqual(fields(option), ['id', 'label', 'group', 'avatarUrl', 'avatarBackupUrl',
                                         'labels', 'official', 'extraSummary', 'searchAliases'])
        for source in (PAGES, VOICE, REPOSITORY):
            self.assertNotIn('@kefu.openim', source)
            self.assertIn('CustomerServiceContactContract.isCustomerService(', source)


if __name__ == '__main__':
    unittest.main(verbosity=2)
