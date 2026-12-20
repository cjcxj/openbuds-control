package io.github.cjcxj.openbudscontrol;

import java.util.Locale;
import static io.github.cjcxj.openbudscontrol.Translations.*;

final class LanguageTest {
    private static int checks;

    private static void check(boolean condition, String description) {
        checks++;
        if (!condition) throw new AssertionError(description);
    }

    private static void expect(Translations language, String source, String expected) {
        CharSequence actual = language.translate(source);
        check(expected.equals(actual), language + " " + source + " -> " + actual + ", expected " + expected);
    }

    private static void preferences() {
        check(values().length == 5, "five menu choices");
        for (Translations lang : values()) {
            check(resolve(lang.name(), lang == jaJP ? Locale.US : Locale.JAPAN) == lang, "restore " + lang);
            check(lang.translate(lang.title) == lang.title, "autonym " + lang);
        }
        check(resolve(null, Locale.CHINA) == zhCN, "simplified");
        check(resolve(null, Locale.TAIWAN) == zhTW, "traditional");
        check(resolve(null, Locale.forLanguageTag("zh-HK")) == zhTW, "Hong Kong");
        check(resolve(null, Locale.forLanguageTag("zh-MO")) == zhTW, "Macao");
        check(resolve(null, Locale.forLanguageTag("zh-Hant-CN")) == zhTW, "explicit traditional");
        check(resolve(null, Locale.forLanguageTag("zh-Hans-TW")) == zhCN, "explicit simplified");
        check(resolve("invalid", Locale.JAPAN) == jaJP, "ignore stale preference");
        check(resolve("", Locale.KOREA) == koKR, "empty preference");
        check(resolve(null, Locale.UK) == enUS && resolve(null, Locale.ITALY) == enUS, "English fallback");
    }

    private static void content() {
        String[] tabs = {"设备", "声景", "录音", "我的"};
        String[][] labels = {tabs, {"裝置", "聲景", "錄音", "我的"}, {"Device", "Sounds", "Record", "Me"},
                {"デバイス", "サウンド", "録音", "マイページ"}, {"기기", "사운드", "녹음", "내 정보"}};
        for (Translations lang : values()) {
            for (int i = 0; i < tabs.length; i++) expect(lang, tabs[i], labels[lang.ordinal()][i]);
            StringBuilder richText = new StringBuilder("设备");
            check(lang.translate(richText) == richText && lang.translate(null) == null, "preserve CharSequence");
            for (String raw : new String[]{"", " ", "12:34", "00:00:01 / 02:11:04", "009% ↑", "AAC/SBC", "aptX HD",
                    "我的设备 录音.mp3", "小林的左耳", "设备设置_2026", " 设备 ", "通透强度：2a", "降噪强度：3\n私人",
                    "我的  ·  配色", "5 分钟.wav", "设备文件 · 9 条.opus", "https://example.org/设备", "FF 01 03 31"}) {
                check(lang.translate(raw) == raw, "unexpected substitution: " + raw);
            }
        }
        for (String key : new String[]{"应用语言", "搜索设备  ›", "○  未连接", "噪声控制", "主动降噪", "通透", "抗风噪",
                "游戏模式", "入耳检测", "双设备连接", "查找耳机", "语音助手", "耳机语音语言", "轻拍控制", "音效预设",
                "最近连接", "型号图鉴", "白噪声", "壁炉微火", "队列", "收藏", "睡眠定时", "混音", "导入本地音频",
                "开始录音", "停止并保存", "开启接收", "删除本地录音？", "播放", "导出", "配对帮助", "用户协议",
                "检查更新", "下载并校验", "固件升级", "通信日志", "更新产品图与配色", "正在更新产品图…", "产品图已更新，可离线查看。",
                "产品图与配色已是最新。", "更新失败，已保留原有产品图。", "恢复中断的升级"}) {
            for (Translations lang : new Translations[]{enUS, koKR}) {
                String result = lang.translate(key).toString();
                check(!result.isEmpty() && !result.matches(".*[一-龥].*"), lang + " missing " + key);
            }
        }
    }

    private static void devices() {
        expect(enUS,"文件格式和传输校验通过，未验证厂商签名。\nJLUFW 镜像 2267456 字节 · Loader CRC16 × 11\nSHA-256\n8cf69829",
                "Format and transfer verified. Vendor signature unverified.\nJLUFW image, 2267456 bytes · Loader CRC16 × 11\nSHA-256\n8cf69829");
        expect(zhTW, "降噪强度：5", "降噪強度：5");
        expect(enUS, "降噪强度：—", "ANC level: —");
        expect(koKR, "通透强度：1", "주변음 강도: 1");
        expect(jaJP, "左耳 08%(充)   右耳 —   充电仓 100%", "左 08% ↑   右 —   ケース 100%");
        expect(enUS, "模式：主动降噪    高品质音频：aptX Adaptive    音效：流行", "Mode: ANC    Codec: aptX Adaptive    EQ: Pop");
        expect(enUS, "模式：—    高品质音频：—    音效：—", "Mode: —    Codec: —    EQ: —");
        expect(enUS, "当前协议：未连接 · 单耳可直接操作", "Protocol: Disconnected · Single earbud supported");
        expect(enUS, "已连接 · BLE · RS Common V2", "Connected · BLE · RS Common V2");
        expect(enUS, "正在连接 · F8 / SPP", "Connecting · F8 / SPP");
        expect(jaJP, "已列出配对设备（0）", "ペアリング済み（0）");
        expect(enUS, "AAC/SBC   ·   配色", "AAC/SBC   ·   Color");
        expect(enUS, "耳机当前设置  ·  LDAC", "Current codec  ·  LDAC");
        expect(enUS, "耳机未接受「音频协议 LHDC」（ACK 0F 01）", "Codec LHDC rejected (ACK 0F 01)");
        expect(enUS, "正常、通透、抗风噪、主动降噪", "Normal, Ambient, Wind cut, ANC");
        expect(koKR, "右耳轻拍 · 双击", "오른쪽 탭 · 두 번");
        expect(enUS, "左耳长按", "Left · Hold");
        expect(enUS, "左耳长按，游戏模式", "Left · Hold · Game mode");
        expect(enUS, "右耳轻拍 · 双击 · 下一曲，请以耳机反馈为准", "Right tap · 2 taps · Next. Check the earbuds for confirmation.");
        expect(jaJP, "提示音等级 · 0 级，请以耳机反馈为准", "通知音レベル · 0。イヤホンの応答を確認してください。");
        expect(enUS, "0 级", "Level 0");
        expect(jaJP, "5 级", "レベル 5");
        expect(enUS, "查看全部 12 台设备", "Show all (12)");
        String name = "录音 $2 \\ @1 · 设备";
        String mac = "00:01:AB:CD:EF:09";
        expect(enUS, "已选择：" + name + "\n" + mac + " · 未识别", "Selected: " + name + "\n" + mac + " · Unrecognized");
        expect(enUS, "✓ " + name + "  [已配对]\n" + mac + "\nStarRing2 · RS Common V2 · SPP 支持",
                "✓ " + name + "  [Paired]\n" + mac + "\nStarRing2 · RS Common V2 · SPP supported");
        expect(jaJP, "设备\n" + mac + "   RSSI -88\n未识别", "设备\n" + mac + "   RSSI -88\n未識別");
        expect(enUS, "固件版本：v01.02$1", "Firmware: v01.02$1");
    }

    private static void media() {
        expect(enUS, "当前 · 水声  01:00:09", "Current · Water  01:00:09");
        expect(jaJP, "静室   /   2 · 7", "室内   /   2 · 7");
        expect(zhTW, "15 分钟", "15 分鐘");
        expect(enUS, "正在混音 · 3 路", "Mixing · 3 tracks");
        expect(koKR, "混音 +2", "믹스 +2");
        expect(enUS, "导入 · 设备$1.ogg", "Import · 设备$1.ogg");
        expect(enUS, "删除「我的录音$1」？", "Delete “我的录音$1”?");
        expect(enUS, "左耳 0/80 分钟    右耳 2/80 分钟\n通话录音 · 右耳", "L 0/80 min    R 2/80 min\nCall recording · Right");
        expect(enUS, "设备文件 · 0 条", "Device files · 0");
        expect(enUS, "录音 · 02:00\n左耳 · 类型 3", "录音 · 02:00\nLeft · Type 3");
        expect(enUS, "已接收 1.2 MB", "Received 1.2 MB");
        expect(enUS, "当前版本  3.2.1 (013)", "Version  3.2.1 (013)");
        expect(enUS, "查询型号  ring_2\n发布版本  203 · 发现新版本\n\n更新说明\n内容 $1\n设备", "Model  ring_2\nRelease  203 · Update available\n\nRelease notes\n内容 $1\n设备");
        String release = "查询型号  ring_2\n发布版本  203 · 发现新版本\n\n更新说明\n";
        String translated = "Model  ring_2\nRelease  203 · Update available\n\nRelease notes\n";
        expect(enUS, release + "设备\n升级需要官方应用构建号 0019 或更高版本。\n暂无可校验的下载包。",
                translated + "设备\nRequires official app build 0019 or later.\nNo verifiable download available.");
        expect(enUS, release + "厂商未提供更新说明\n暂无可校验的下载包。",
                translated + "No release notes provided\nNo verifiable download available.");
        expect(enUS, "官方应用有新版本\n已安装版本  3.2.1 (01)\n官方发布版本  3.3 (02)\n\n声景",
                "Official app update available\nInstalled  3.2.1 (01)\nOfficial release  3.3 (02)\n\n声景");
    }

    public static void main(String[] args) {
        preferences();
        content();
        devices();
        media();
        System.out.println("LanguageTest passed: " + checks + " checks across " + values().length + " languages");
    }
}
