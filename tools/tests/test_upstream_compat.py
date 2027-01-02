"""RikkaHub 3.5.1 compatibility checks, runnable without Android or upstream git refs."""
import json
from pathlib import Path
import re
import sqlite3
import unittest
from xml.etree import ElementTree


ROOT = Path(__file__).resolve().parents[2]
MAIN = ROOT / 'app/src/main'
SYNC = MAIN / 'java/me/rerere/rikkahub/data/sync'
SCHEMAS = ROOT / 'app/schemas/me.rerere.rikkahub.data.db.AppDatabase'


class UpstreamCompatTest(unittest.TestCase):
    def test_release_metadata_and_translations_have_one_source(self):
        # Official d5ff9163d:app/schemas/me.rerere.rikkahub.data.db.AppDatabase/36.json
        source = (SYNC / 'UpstreamCompat.kt').read_text()
        self.assertIn('TARGET_VERSION = "3.5.1"', source)
        self.assertIn('TARGET_DB_VERSION = 36', source)
        self.assertIn('TARGET_IDENTITY_HASH = "8f4773902922a17974986d8e4646c090"', source)
        for locale in ('values', 'values-zh', 'values-zh-rTW'):
            resources = ElementTree.parse(MAIN / 'res' / locale / 'strings.xml')
            desc = resources.find("string[@name='backup_page_upstream_export_desc']").text
            self.assertEqual(1, desc.count('%1$s'))
            self.assertNotIn('3.3.0', desc)

    def test_projected_columns_and_workspace_sql(self):
        source = (SYNC / 'UpstreamDatabase.kt').read_text()
        targets = {name: re.findall(r'"(\w+)"', fields) for name, fields in
                   re.findall(r'"(\w+)" to listOf\((.*?)\)', source, re.S)}
        self.assertEqual(set(targets), {'ConversationEntity', 'workspaces', 'usage_record', 'conversation_folder'})
        db = sqlite3.connect(':memory:')
        self.addCleanup(db.close)
        db.execute('PRAGMA foreign_keys = ON')
        # Start from the fork's last checked-in schema; add the columns used by the export.
        for entity in json.loads((SCHEMAS / '35.json').read_text())['database']['entities']:
            db.execute(entity['createSql'].replace('${TABLE_NAME}', entity['tableName']))
        for table, columns in {
            'ConversationEntity': ['is_archived', 'preview', 'workspace_folder_bindings'],
            'workspaces': ['storage_mounts', 'tool_runtime', 'sandbox_config', 'sandbox_id'],
            'conversation_folder': ['workspace_id', 'workspace_ids'],
            'usage_record': ['cost'],
        }.items():
            for column in columns:
                db.execute(f'ALTER TABLE {table} ADD COLUMN {column} TEXT')
        db.execute("INSERT INTO ConversationEntity(id,title,nodes,create_at,update_at,preview) "
                   "VALUES('c','chat','[]',1,2,'keep')")
        db.execute("INSERT INTO message_node(id,conversation_id,node_index,messages,select_index) "
                   "VALUES('n','c',0,'[]',0)")
        db.execute("INSERT INTO workspaces(id,name,root,shell_status,created_at,updated_at,ssh_config,"
                   "sandbox_config,sandbox_id) VALUES('w','test','root','READY',1,2,?,?,'keep')",
                   ('{"host":"host","encryptedPassword":"old","jumpHost":{"encryptedPrivateKey":"old"}}',
                    '{"template":"test","encryptedApiKey":"old"}'))
        updates, page = re.findall(r'"""(.*?)"""\.trimIndent\(\)', source, re.S)
        self.assertEqual(len(db.execute(page, (0,)).fetchall()), 1)
        db.execute(updates)
        drop = re.search(r'"(ALTER TABLE .*? DROP COLUMN .*?)"', source).group(1)
        for table, keep in targets.items():
            columns = [row[1] for row in db.execute(f'PRAGMA table_info({table})')]
            self.assertTrue(set(keep) <= set(columns))
            for column in set(columns) - set(keep):
                db.execute(drop.replace('$table', table).replace('$quoted', column))
        row = db.execute('SELECT ssh_config, sandbox_config, sandbox_id FROM workspaces').fetchone()
        self.assertEqual(json.loads(row[0]), {'host': 'host', 'jumpHost': {}})
        self.assertEqual(json.loads(row[1]), {'template': 'test'})
        self.assertEqual(row[2], 'keep')
        self.assertEqual(db.execute('SELECT preview FROM ConversationEntity').fetchone(), ('keep',))
        self.assertEqual(db.execute('SELECT id FROM message_node').fetchone(), ('n',))
        self.assertFalse(db.execute('PRAGMA foreign_key_check').fetchall())
        self.assertEqual(db.execute('PRAGMA integrity_check').fetchone(), ('ok',))
