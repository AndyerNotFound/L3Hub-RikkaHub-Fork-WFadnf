"""Source guards for transparent provider logo backgrounds."""
from pathlib import Path
import unittest

ROOT = Path(__file__).resolve().parents[2]
UI = ROOT / 'app/src/main/java/me/rerere/rikkahub/ui'

PROVIDER_LOGO_SOURCES = (
    'pages/setting/SettingProviderPage.kt',
    'pages/setting/SettingMediaPage.kt',
    'pages/setting/SettingMediaProviderDetailPage.kt',
    'pages/setting/SettingSpeechPage.kt',
    'pages/setting/SettingSearchPage.kt',
    'pages/setting/components/ProviderSheets.kt',
    'components/ai/SearchPicker.kt',
    'components/message/ChatMessageAvatar.kt',
    'pages/chat/ChatListPreview.kt',
    'pages/chat/ConversationExport.kt',
    'pages/mediacreation/MediaCreationComposer.kt',
    'pages/quickstart/QuickStartDeepSeekTab.kt',
)


def auto_ai_icon_calls(source: str) -> list[str]:
    calls: list[str] = []
    start = 0
    while True:
        start = source.find('AutoAIIcon(', start)
        if start < 0:
            return calls
        depth = 0
        for index in range(source.index('(', start), len(source)):
            if source[index] == '(':
                depth += 1
            elif source[index] == ')':
                depth -= 1
                if depth == 0:
                    calls.append(source[start:index + 1])
                    start = index + 1
                    break


class ProviderLogoBackgroundTest(unittest.TestCase):
    def test_provider_avatar_defaults_to_a_transparent_background(self):
        provider = (UI / 'components/ui/ProviderAvatar.kt').read_text(encoding='utf-8')
        self.assertIn('color: Color = Color.Transparent', provider)
        self.assertNotIn('color: Color = MaterialTheme.colorScheme.secondaryContainer', provider)
        # 自定义头像仍走同一色参，不会在图片后面又垫一层圆底色
        self.assertIn('Surface(modifier = modifier, shape = CircleShape, color = color)', provider)

    def test_provider_logo_call_sites_use_transparent_background(self):
        for relative in PROVIDER_LOGO_SOURCES:
            source = (UI / relative).read_text(encoding='utf-8')
            calls = auto_ai_icon_calls(source)
            self.assertTrue(calls, f'{relative} lost its provider logo call')
            for call in calls:
                self.assertIn(
                    'Color.Transparent',
                    call,
                    f'{relative} provider logo still draws a background: {" ".join(call.split())}',
                )

    def test_linked_provider_logos_are_cached_until_the_avatar_changes(self):
        files = ROOT / 'app/src/main/java/me/rerere/rikkahub/data/files'
        manager = (files / 'FilesManager.kt').read_text(encoding='utf-8')
        self.assertIn('PROVIDER_AVATAR_CACHE_DIR', manager)
        self.assertIn('cachedProviderAvatarUrl(url: String)', manager)
        self.assertIn('cacheProviderAvatarFromUrl(url: String)', manager)
        self.assertIn('providerAvatarCache.uri(url) ?: downloadProviderAvatar(url)', manager)
        self.assertIn('providerAvatarCache.discard(url)', manager)
        self.assertIn('okHttpClient.newBuilder()', manager)

        cache = (files / 'ProviderAvatarCache.kt').read_text(encoding='utf-8')
        self.assertIn('fun find(url: String): File?', cache)
        self.assertIn('MessageDigest.getInstance("SHA-256")', cache)
        self.assertIn('fun discard(url: String)', cache)

        provider = (UI / 'components/ui/ProviderAvatar.kt').read_text(encoding='utf-8')
        self.assertIn('rememberCachedRemoteProviderAvatar', provider)
        self.assertIn('filesManager.cachedProviderAvatarUrl(value.url)', provider)
        self.assertIn('filesManager.cacheProviderAvatarFromUrl(value.url)', provider)
        self.assertIn('LaunchedEffect(value.url)', provider)
        self.assertIn('ProviderAvatarContent(provider, modifier, resolved, color)', provider)


if __name__ == '__main__':
    unittest.main()
