package io.github.cjcxj.openbudscontrol;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Names and order follow the 3.2.1 SystemLanguage menu. */
enum Translations {
    zhCN("简体中文"), zhTW("繁體中文"), enUS("English"), jaJP("日本語"), koKR("한국어");

    final String title;
    Translations(String title) { this.title = title; }

    static Translations resolve(String saved, Locale locale) {
        for (Translations language : values()) if (language.name().equals(saved)) return language;
        switch (locale.getLanguage()) {
            case "zh":
                if ("Hant".equals(locale.getScript())) return zhTW;
                if ("Hans".equals(locale.getScript())) return zhCN;
                String region = locale.getCountry();
                return "TW".equals(region) || "HK".equals(region) || "MO".equals(region) ? zhTW : zhCN;
            case "ja": return jaJP;
            case "ko": return koKR;
            default: return enUS;
        }
    }

    CharSequence translate(CharSequence source) {
        if (this == zhCN || !(source instanceof String) || source.length() == 0) return source;
        String value = (String) source;
        String[] exact = Dictionary.words.get(value);
        if (exact != null) return exact[ordinal() - 1];
        // Timers, percentages, Bluetooth addresses and codec names update frequently.
        if (!hasChinese(value)) return source;
        for (Rule rule : Dictionary.rules) {
            if (!value.startsWith(rule.prefix)) continue;
            Matcher match = rule.pattern.matcher(value);
            if (match.matches()) return rule.render(this, match);
        }
        return source;
    }

    private static boolean hasChinese(String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch >= '\u4e00' && ch <= '\u9fff') return true;
        }
        return false;
    }

    // $1 copies a capture verbatim. @1 is reserved for a known UI label. Never
    // interpret a captured name, file title or version as another template.
    private static final class Rule {
        final String prefix;
        final Pattern pattern;
        final String[] formats;

        Rule(String prefix, String tail, String[] formats) {
            this.prefix = prefix;
            this.pattern = Pattern.compile(Pattern.quote(prefix) + tail);
            this.formats = formats;
        }

        String render(Translations language, Matcher match) {
            int column = language.ordinal() - 1;
            String format = formats[column];
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < format.length(); i++) {
                char ch = format.charAt(i);
                if (ch == '$' || ch == '@') {
                    String value = match.group(format.charAt(++i) - '0');
                    if (value == null) continue;
                    String[] words = ch == '@' ? Dictionary.words.get(value) : null;
                    out.append(words == null ? value : words[column]);
                } else out.append(ch);
            }
            return out.toString();
        }
    }

    // Loaded lazily so the original Simplified Chinese UI needs no dictionary.
    private static final class Dictionary {
        static final Map<String, String[]> words = new HashMap<>();
        static final List<Rule> rules = new ArrayList<>();

        static void add(String source, String tw, String en, String ja, String ko) {
            if (words.put(source, new String[]{tw, en, ja, ko}) != null)
                throw new IllegalStateException("Duplicate translation: " + source);
        }

        static void rule(String prefix, String tail, String tw, String en, String ja, String ko) {
            rules.add(new Rule(prefix, tail, new String[]{tw, en, ja, ko}));
        }

        static {
            common();
            connection();
            controls();
            preferences();
            sound();
            recording();
            services();
            firmware();
            templates();
        }

        static void common() {
            add("应用语言", "應用程式語言", "App language", "アプリの言語", "앱 언어");
            add("深色模式", "深色模式", "Dark mode", "ダークモード", "다크 모드");
            add("籁特易耳原生", "籟特易耳原生", "LEITEYRE Native", "LEITEYRE ネイティブ版", "LEITEYRE 네이티브");
            add("我的设备", "我的裝置", "My devices", "マイデバイス", "내 기기");
            add("设备", "裝置", "Device", "デバイス", "기기");
            add("声景", "聲景", "Sounds", "サウンド", "사운드");
            add("录音", "錄音", "Record", "録音", "녹음");
            add("我的", "我的", "Me", "マイページ", "내 정보");
            add("设备连接", "裝置連線", "Connections", "デバイス接続", "기기 연결");
            add("个性化设置", "個人化設定", "Personalization", "カスタマイズ", "맞춤 설정");
            add("固件升级", "韌體更新", "Firmware update", "ファームウェア更新", "펌웨어 업데이트");
            add("通过蓝牙升级", "透過藍牙更新", "Update over Bluetooth", "Bluetooth で更新", "블루투스로 업데이트");
            add("开始升级", "開始更新", "Start update", "更新を開始", "업데이트 시작");
            add("正在连接升级通道…", "正在連接更新通道…", "Connecting to update service…", "更新サービスに接続中…", "업데이트 서비스 연결 중…");
            add("传输进度", "傳輸進度", "Transfer progress", "転送の進行状況", "전송 진행률");
            add("正在重新识别升级设备…", "正在重新識別更新裝置…", "Looking for the device in update mode…", "更新モードの機器を探しています…", "업데이트 모드의 기기를 찾는 중…");
            add("恢复中断的升级", "繼續中斷的更新", "Resume interrupted update", "中断した更新を再開", "중단된 업데이트 재개");
            add("上次升级在切换连接后中断。可重新校验原固件并查找引导设备。", "上次更新在切換連線後中斷。可重新驗證原韌體並搜尋更新裝置。", "The last update was interrupted during reconnection. Verify the original firmware and find the device in update mode.", "再接続中に更新が中断されました。元のファームウェアを検証し、更新モードの機器を検索できます。", "재연결 중 업데이트가 중단되었습니다. 기존 펌웨어를 검증하고 업데이트 모드 기기를 찾을 수 있습니다.");
            add("请确认两只耳机均已出仓且电量充足。引导模式下无法重新读取双耳电量。仅在固件和设备均匹配时继续写入。", "請確認兩耳均已取出且電量充足。引導模式下無法重新讀取電量。僅在韌體與裝置相符時繼續寫入。", "Keep both earbuds charged and out of the case. Battery levels are unavailable in bootloader mode. Writing resumes only if the firmware and device match.", "両方のイヤホンを十分に充電し、ケースから取り出してください。ブートローダーでは電池残量を取得できません。元のファームウェアと機器が一致した場合のみ書き込みを再開します。", "양쪽 이어폰을 충분히 충전하고 케이스에서 꺼내세요. 부트로더에서는 배터리 확인이 불가능합니다. 기존 펌웨어와 기기가 일치할 때만 쓰기를 재개합니다.");
            add("原升级包已变更或不再适用，无法恢复。", "原更新檔已變更或不再適用，無法繼續。", "The original package changed or is no longer eligible. Cannot resume.", "元の更新ファイルが変更されたか、適用できないため再開できません。", "기존 업데이트 파일이 변경되었거나 사용할 수 없어 재개할 수 없습니다.");
            add("请开启蓝牙并允许扫描，等待其他连接结束。", "請開啟藍牙並允許掃描，等待其他連線結束。", "Enable Bluetooth and scanning, then wait for other connections to finish.", "Bluetooth とスキャンを有効にして、ほかの接続が終了するまでお待ちください。", "블루투스와 검색을 허용한 후 다른 연결이 끝날 때까지 기다리세요.");
            add("固件阶段已结束，资源尚未更新。请在官方应用中继续。", "韌體階段已結束，資源尚未更新。請在官方應用程式中繼續。", "Firmware transfer ended. Resources still need updating. Continue in the official app.", "ファームウェアの転送が終了しました。公式アプリでリソースの更新を続けてください。", "펌웨어 전송이 끝났습니다. 공식 앱에서 리소스 업데이트를 계속하세요.");
            add("升级设备重连超时", "更新裝置重新連線逾時", "Timed out reconnecting in update mode", "更新時の再接続がタイムアウトしました", "업데이트 기기 재연결 시간 초과");
            add("升级设备扫描失败", "更新裝置掃描失敗", "Unable to scan for the update device", "更新機器を検索できませんでした", "업데이트 기기 검색 실패");
            add("升级设备连接失败", "更新裝置連線失敗", "Unable to connect in update mode", "更新モードで接続できませんでした", "업데이트 모드 연결 실패");
            add("固件引导文件目录或校验值异常，请重新下载。", "韌體引導檔案目錄或校驗值異常，請重新下載。", "Invalid loader directory or checksum. Download the firmware again.", "ローダーの一覧またはチェックサムが無効です。再ダウンロードしてください。", "로더 목록 또는 체크섬이 올바르지 않습니다. 다시 다운로드하세요.");
            add("升级设备模式或型号不匹配", "更新裝置模式或型號不符", "Unexpected device or update mode", "機種または更新モードが一致しません", "기기 모델 또는 업데이트 모드 불일치");
            add("杰理设备认证或信息查询失败", "傑理裝置驗證或資訊查詢失敗", "JieLi device authentication or query failed", "JieLi 機器の認証または情報取得に失敗しました", "JieLi 기기 인증 또는 정보 조회 실패");
            add("杰理升级已取消", "傑理更新已取消", "JieLi update canceled", "JieLi 更新をキャンセルしました", "JieLi 업데이트 취소됨");
            add("杰理升级失败", "傑理更新失敗", "JieLi update failed", "JieLi 更新に失敗しました", "JieLi 업데이트 실패");
            add("设备需要额外的资源包，请使用官方应用继续升级。", "裝置需要額外的資源包，請使用官方應用程式繼續更新。", "An additional resource package is required. Continue in the official app.", "追加のリソースが必要です。公式アプリで更新を続けてください。", "추가 리소스가 필요합니다. 공식 앱에서 업데이트를 계속하세요.");
            add("SPP 升级回执格式错误", "SPP 更新回應格式錯誤", "Invalid SPP update response", "SPP 更新応答の形式が不正です", "SPP 업데이트 응답 형식 오류");
            add("重连后设备回报了目标版本", "重新連線後裝置回報了目標版本", "Device reported the target version after reconnecting", "再接続後に対象バージョンを確認しました", "재연결 후 목표 버전이 확인되었습니다");
            add("设备回报的版本与目标版本不一致", "裝置回報的版本與目標版本不符", "Device version differs from the target", "対象バージョンと一致しません", "기기 버전이 목표 버전과 다릅니다");
            add("请扫描 BLE 并选择带硬件编号的设备，连接后再升级。", "請掃描 BLE 並連線至有硬體編號的裝置後再更新。", "Run a BLE scan and connect to a device with a hardware ID before updating.", "BLE スキャンでハードウェア ID のある機器を選び、接続してから更新してください。", "BLE 검색에서 하드웨어 ID가 있는 기기에 연결한 후 업데이트하세요.");
            add("升级前请取出两只耳机，等待双耳回报电量。", "更新前請取出兩隻耳機，等待兩耳回報電量。", "Remove both earbuds from the case and wait for both battery levels.", "両方のイヤホンをケースから取り出し、電池残量の表示をお待ちください。", "이어폰을 모두 꺼내고 양쪽 배터리가 표시될 때까지 기다리세요.");
            add("校验新版本后可通过蓝牙升级。此功能尚未通过真机验证。", "驗證新版本後可透過藍牙更新。此功能尚未經實機驗證。", "Verify the new firmware to update over Bluetooth. Untested on physical earbuds.", "新しいファームウェアを検証すると Bluetooth で更新できます。実機未検証です。", "새 펌웨어를 검증하면 블루투스로 업데이트할 수 있습니다. 실기기에서 검증되지 않았습니다.");
            add("将写入耳机固件。此功能未经真机验证，失败可能导致耳机无法使用。请保持电量充足、双耳在仓外，升级期间不要退出应用或断开蓝牙。", "將寫入耳機韌體。此功能未經實機驗證，失敗可能導致耳機無法使用。請確保電量充足，兩耳放在盒外，更新期間請勿退出應用程式或中斷藍牙。", "This writes firmware to your earbuds. It has not been tested on physical earbuds. Failure could leave them unusable. Keep both earbuds charged and out of the case, stay in the app and keep Bluetooth connected.", "イヤホンにファームウェアを書き込みます。実機未検証で、失敗すると使用できなくなるおそれがあります。両方を十分に充電してケースから出し、アプリと Bluetooth 接続を維持してください。", "이어폰에 펌웨어를 기록합니다. 실기기에서 검증되지 않았으며 실패하면 사용이 불가능해질 수 있습니다. 양쪽을 충분히 충전하여 케이스에서 꺼내고 앱과 블루투스 연결을 유지하세요.");
            add("传输完成，等待重连并核对固件版本。", "傳輸完成，等待重新連線並核對韌體版本。", "Transfer complete. Waiting to reconnect and check the firmware version.", "転送完了。再接続後にバージョンを確認します。", "전송 완료. 재연결 후 펌웨어 버전을 확인합니다.");
            add("已保留 Opus 原件，可在导出时重试 WAV 转换。", "已保留 Opus 原檔，可在匯出時重試 WAV 轉換。", "Opus saved. Retry WAV conversion when exporting.", "Opus を保存しました。書き出し時に WAV 変換を再試行できます。", "Opus가 저장되었습니다. 내보낼 때 WAV 변환을 다시 시도하세요.");
            add("通信日志", "通訊記錄", "Connection log", "通信ログ", "통신 기록");
            add("耳机设置", "耳機設定", "Earbud settings", "イヤホン設定", "이어폰 설정");
            add("返回", "返回", "Back", "戻る", "뒤로");
            add("取消", "取消", "Cancel", "キャンセル", "취소");
            add("确认", "確認", "Confirm", "確認", "확인");
            add("应用", "套用", "Apply", "適用", "적용");
            add("保存", "儲存", "Save", "保存", "저장");
            add("恢复默认", "還原預設值", "Reset", "初期値に戻す", "기본값 복원");
            add("重试", "重試", "Retry", "再試行", "다시 시도");
            add("清空", "清除", "Clear", "消去", "지우기");
            add("删除", "刪除", "Delete", "削除", "삭제");
            add("知道了", "知道了", "Got it", "了解", "확인");
            add("开启", "開啟", "On", "オン", "켜기");
            add("关闭", "關閉", "Off", "オフ", "끄기");
            add("已开启", "已開啟", "On", "オン", "켜짐");
            add("已关闭", "已關閉", "Off", "オフ", "꺼짐");
            add("未知", "未知", "Unknown", "不明", "알 수 없음");
            add("未回报", "尚未回報", "No data", "未取得", "정보 없음");
            add("未选择", "尚未選取", "None", "未選択", "선택 안 함");
            add("左耳", "左耳", "Left", "左耳", "왼쪽");
            add("右耳", "右耳", "Right", "右耳", "오른쪽");
            add("双耳", "雙耳", "Both", "両耳", "양쪽");
            add("充电仓", "充電盒", "Case", "ケース", "케이스");
            add("停止", "停止", "Stop", "停止", "정지");
            add("播放", "播放", "Play", "再生", "재생");
            add("暂停", "暫停", "Pause", "一時停止", "일시 정지");
            add("继续", "繼續", "Resume", "再開", "계속");
            add("播放进度", "播放進度", "Playback progress", "再生位置", "재생 위치");
            add("加载中", "載入中", "Loading", "読込中", "불러오는 중");
        }

        static void connection() {
            add("连接超时，请检查耳机状态", "連線逾時，請檢查耳機狀態", "Connection timed out. Check your earbuds.", "接続時間切れ。イヤホンを確認してください。", "연결 시간 초과. 이어폰 상태를 확인하세요.");
            add("未发现设备，请确认耳机在附近并重新扫描", "未找到裝置，請確認耳機在附近並重新掃描", "No devices found. Bring the earbuds closer and scan again.", "デバイスが見つかりません。イヤホンを近づけて再検索してください。", "기기를 찾을 수 없습니다. 이어폰을 가까이 두고 다시 검색하세요.");
            add("连接设备", "連接裝置", "Connect device", "デバイスを接続", "기기 연결");
            add("添加耳机", "新增耳機", "Add earbuds", "イヤホンを追加", "이어폰 추가");
            add("搜索设备", "搜尋裝置", "Find devices", "デバイスを検索", "기기 검색");
            add("搜索设备  ›", "搜尋裝置  ›", "Find devices  ›", "検索  ›", "기기 검색  ›");
            add("重新连接  ›", "重新連線  ›", "Reconnect  ›", "再接続  ›", "다시 연결  ›");
            add("重新连接", "重新連線", "Reconnect", "再接続", "다시 연결");
            add("请稍候", "請稍候", "Please wait", "しばらくお待ちください", "잠시만 기다려 주세요");
            add("●  已连接", "●  已連線", "●  Connected", "●  接続済み", "●  연결됨");
            add("●  连接中…", "●  連線中…", "●  Connecting…", "●  接続中…", "●  연결 중…");
            add("○  未连接", "○  未連線", "○  Disconnected", "○  未接続", "○  연결 안 됨");
            add("未连接", "未連線", "Disconnected", "未接続", "연결 안 됨");
            add("已连接", "已連線", "Connected", "接続済み", "연결됨");
            add("连接已断开", "連線已中斷", "Disconnected", "接続が切れました", "연결이 끊어졌습니다");
            add("等待连接…", "等待連線…", "Waiting for connection…", "接続待ち…", "연결 대기 중…");
            add("协议", "通訊協定", "Protocol", "プロトコル", "프로토콜");
            add("传输", "傳輸方式", "Transport", "通信方式", "전송 방식");
            add("自动识别", "自動偵測", "Auto-detect", "自動検出", "자동 감지");
            add("自动", "自動", "Auto", "自動", "자동");
            add("权限", "權限", "Access", "権限", "권한");
            add("扫描 BLE", "掃描 BLE", "Scan BLE", "BLE 検索", "BLE 검색");
            add("已配对", "已配對", "Paired", "ペア済み", "페어링됨");
            add("自动连接", "自動連線", "Auto-connect", "自動接続", "자동 연결");
            add("连接", "連線", "Connect", "接続", "연결");
            add("断开", "中斷", "Disconnect", "切断", "연결 해제");
            add("刷新状态", "更新狀態", "Refresh", "更新", "새로고침");
            add("系统蓝牙设置", "系統藍牙設定", "Bluetooth settings", "Bluetooth 設定", "블루투스 설정");
            add("连接偏好", "連線偏好設定", "Connection preferences", "接続設定", "연결 설정");
            add("设备状态", "裝置狀態", "Device status", "デバイスの状態", "기기 상태");
            add("未命名设备", "未命名裝置", "Unnamed device", "名称未設定", "이름 없는 기기");
            add("还没有选择设备", "尚未選取裝置", "No device selected", "デバイス未選択", "선택한 기기 없음");
            add("还没有设备。点击“扫描 BLE”或“已配对”。", "尚無裝置。請點「掃描 BLE」或「已配對」。", "Tap Scan BLE or Paired to find devices.", "「BLE 検索」または「ペア済み」をタップしてください。", "BLE 검색 또는 페어링됨을 눌러 기기를 찾으세요.");
            add("更改后重新连接生效。自动模式优先使用耳机支持的链路，失败时尝试另一种。", "重新連線後生效。自動模式會優先使用耳機支援的連線方式，失敗時改試另一種。", "Reconnect to apply changes. Auto tries the preferred connection first and switches if it fails.", "再接続後に反映されます。自動ではイヤホンに適した方式を優先し、失敗時に別の方式を試します。", "다시 연결하면 적용됩니다. 자동 모드에서는 이어폰이 지원하는 방식을 먼저 시도하고 실패하면 다른 방식으로 연결합니다.");
            add("需要蓝牙权限才能扫描和连接", "需要藍牙權限才能掃描和連線", "Allow Bluetooth access to scan and connect.", "検索と接続には Bluetooth の許可が必要です。", "검색 및 연결을 위해 블루투스 권한을 허용하세요.");
            add("蓝牙权限已就绪", "已取得藍牙權限", "Bluetooth access granted", "Bluetooth 許可済み", "블루투스 권한 허용됨");
            add("缺少蓝牙权限", "缺少藍牙權限", "Bluetooth permission required", "Bluetooth の許可が必要です", "블루투스 권한 필요");
            add("无蓝牙适配器", "無藍牙介面卡", "Bluetooth unavailable", "Bluetooth 非対応", "블루투스를 사용할 수 없음");
            add("正在扫描 BLE…", "正在掃描 BLE…", "Scanning for BLE devices…", "BLE 検索中…", "BLE 검색 중…");
            add("扫描结束，选择设备后连接", "掃描完成，請選取裝置以連線", "Scan complete. Select a device to connect.", "検索完了。接続するデバイスを選んでください。", "검색 완료. 연결할 기기를 선택하세요.");
            add("请先选择设备", "請先選取裝置", "Select a device first", "デバイスを選んでください", "먼저 기기를 선택하세요");
            add("请先连接设备", "請先連接裝置", "Connect a device first", "デバイスを接続してください", "먼저 기기를 연결하세요");
            add("蓝牙未开启", "藍牙未開啟", "Bluetooth is off", "Bluetooth がオフです", "블루투스가 꺼져 있습니다");
            add("未识别", "無法辨識", "Unrecognized", "未識別", "인식 안 됨");
            add("SPP 支持", "支援 SPP", "SPP supported", "SPP 対応", "SPP 지원");
            add("仅 BLE", "僅 BLE", "BLE only", "BLE のみ", "BLE 전용");
        }

        static void controls() {
            add("噪声控制", "噪聲控制", "Noise control", "ノイズコントロール", "소음 제어");
            add("主动降噪", "主動降噪", "ANC", "ノイキャン", "노이즈 캔슬링");
            add("正常", "正常", "Normal", "通常", "일반");
            add("通透", "通透", "Ambient", "外音取込", "주변음");
            add("抗风噪", "抗風噪", "Wind cut", "風切音低減", "바람 소리 감소");
            add("自适应降噪", "自適應降噪", "Adaptive ANC", "適応型 ANC", "적응형 ANC");
            add("深度降噪", "深度降噪", "Strong ANC", "強力 ANC", "강한 ANC");
            add("动态降噪", "動態降噪", "Dynamic ANC", "動的 ANC", "다이내믹 ANC");
            add("高品质音频", "高品質音訊", "High-quality audio", "高音質オーディオ", "고품질 오디오");
            add("音效预设", "音效預設", "EQ presets", "EQ プリセット", "EQ 프리셋");
            add("原声", "原聲", "Hi-Fi", "原音", "원음");
            add("流行", "流行", "Pop", "ポップ", "팝");
            add("摇滚", "搖滾", "Rock", "ロック", "록");
            add("明亮", "明亮", "Bright", "クリア", "밝게");
            add("自定义", "自訂", "Custom", "カスタム", "사용자 설정");
            add("低音增强", "低音增強", "Bass boost", "低音強調", "저음 강화");
            add("耳机设置与查找", "耳機設定與尋找", "Settings & find earbuds", "イヤホンの設定と検索", "이어폰 설정 및 찾기");
            add("触控与个性化", "觸控與個人化", "Touch & personalization", "タッチ操作とカスタマイズ", "터치 및 맞춤 설정");
            add("使用偏好", "使用偏好", "Preferences", "使用設定", "사용 설정");
            add("游戏模式", "遊戲模式", "Game mode", "ゲームモード", "게임 모드");
            add("入耳检测", "入耳偵測", "In-ear detection", "装着検出", "착용 감지");
            add("触控", "觸控", "Touch controls", "タッチ操作", "터치 제어");
            add("空间音频", "空間音訊", "Spatial audio", "空間オーディオ", "공간 오디오");
            add("双设备连接", "雙裝置連線", "Dual connection", "2台同時接続", "듀얼 연결");
            add("查找耳机", "尋找耳機", "Find earbuds", "イヤホンを探す", "이어폰 찾기");
            add("播放查找提示音", "播放尋找提示音", "Play locator sound", "探索音を鳴らす", "찾기 소리 재생");
            add("提示音音量较大，请先取下耳机。", "提示音音量較大，請先取下耳機。", "Remove your earbuds first. The sound is loud.", "大きな音が鳴ります。先にイヤホンを外してください。", "큰 소리가 나므로 먼저 이어폰을 빼세요.");
            add("连接设备后可切换音频协议", "連接裝置後可切換音訊編碼", "Connect a device to change the codec.", "接続後にコーデックを変更できます。", "기기 연결 후 코덱을 변경할 수 있습니다.");
            add("切换高品质音频", "切換高品質音訊", "Change audio codec", "コーデックの切り替え", "오디오 코덱 변경");
            add("正在确认上一次切换", "正在確認上一次切換", "Checking the previous change", "前回の変更を確認中", "이전 변경 확인 중");
            add("正在等待耳机确认…", "正在等待耳機確認…", "Waiting for the earbuds…", "イヤホンの応答待ち…", "이어폰 응답 대기 중…");
            add("未能确认切换，请刷新设备状态", "無法確認切換，請更新裝置狀態", "Change unconfirmed. Refresh device status.", "変更を確認できません。状態を更新してください。", "변경을 확인할 수 없습니다. 기기 상태를 새로고침하세요.");
            add("已重连，正在读取音频协议…", "已重新連線，正在讀取音訊編碼…", "Reconnected. Checking codec…", "再接続しました。コーデックを確認中…", "다시 연결됨. 코덱 확인 중…");
            add("耳机已断开，正在尝试重新连接…", "耳機已斷線，正在嘗試重新連線…", "Earbuds disconnected. Reconnecting…", "接続が切れました。再接続中…", "이어폰 연결이 끊어졌습니다. 다시 연결하는 중…");
            add("耳机已应答，等待重启或状态回报…", "耳機已回應，等待重新啟動或狀態回報…", "Acknowledged. Waiting for restart or status…", "応答あり。再起動または状態通知を待機中…", "응답 수신. 재시작 또는 상태 보고 대기 중…");
            add("未检测到重启，切换尚未确认", "未偵測到重新啟動，尚未確認切換", "No restart detected. Change unconfirmed.", "再起動が検出されず、変更は未確認です。", "재시작이 감지되지 않아 변경을 확인하지 못했습니다.");
        }

        static void preferences() {
            add("触控映射", "觸控對應", "Touch gestures", "タッチ操作の割り当て", "터치 동작 설정");
            add("轻拍映射", "輕拍對應", "Tap gestures", "タップの割り当て", "탭 동작 설정");
            add("单击", "單擊", "Tap", "1回", "한 번");
            add("双击", "雙擊", "2 taps", "2回", "두 번");
            add("三击", "三擊", "3 taps", "3回", "세 번");
            add("长按", "長按", "Hold", "長押し", "길게");
            add("无作用", "無作用", "None", "操作なし", "기능 없음");
            add("播放 / 暂停", "播放 / 暫停", "Play / pause", "再生 / 停止", "재생 / 일시 정지");
            add("上一曲", "上一曲", "Previous", "前の曲", "이전 곡");
            add("下一曲", "下一曲", "Next", "次の曲", "다음 곡");
            add("增大音量", "提高音量", "Volume +", "音量を上げる", "볼륨 높이기");
            add("降低音量", "降低音量", "Volume −", "音量を下げる", "볼륨 낮추기");
            add("语音助手", "語音助理", "Assistant", "音声アシスト", "음성 비서");
            add("降噪控制", "降噪控制", "Noise control", "ノイズ制御", "소음 제어");
            add("触控已关闭，可在设备页开启。", "觸控已關閉，可在裝置頁開啟。", "Touch is off. Enable it on the Device tab.", "タッチ操作はオフです。デバイス画面でオンにできます。", "터치가 꺼져 있습니다. 기기 탭에서 켜세요.");
            add("点选左耳或右耳的手势来更改功能。", "點選左耳或右耳的手勢來變更功能。", "Tap a gesture on either side to change its action.", "左右の操作をタップして機能を変更できます。", "왼쪽 또는 오른쪽 동작을 눌러 기능을 바꾸세요.");
            add("连接耳机后，可在这里设置左右耳手势、提示音和显示偏好。", "連接耳機後，可在此設定左右耳手勢、提示音和顯示偏好。", "Connect your earbuds to customize gestures, tones and appearance.", "イヤホンを接続すると、左右の操作や通知音、表示を設定できます。", "이어폰을 연결하면 좌우 동작, 알림음 및 표시 설정을 변경할 수 있습니다.");
            add("当前设备名称与协议无法匹配，请在设备页核对型号和协议后重新连接。", "裝置名稱與協定不符，請在裝置頁確認型號與協定後重新連線。", "Device and protocol do not match. Check both on the Device tab and reconnect.", "機種とプロトコルが一致しません。デバイス画面で確認して再接続してください。", "기기와 프로토콜이 일치하지 않습니다. 기기 탭에서 모델과 프로토콜을 확인하고 다시 연결하세요.");
            add("降噪触控轮换", "降噪模式輪替", "Noise modes", "モード切替", "소음 모드 전환");
            add("重新读取耳机设置", "重新讀取耳機設定", "Refresh earbud settings", "イヤホン設定を再取得", "이어폰 설정 새로고침");
            add("读取耳机设置", "讀取耳機設定", "Read earbud settings", "イヤホン設定を取得", "이어폰 설정 읽기");
            add("此连接暂时无法读取手势的当前值，设置后可在耳机上试用。", "此連線無法讀取目前的手勢設定，設定後可在耳機上試用。", "This connection cannot read gestures. Try them on the earbuds after setup.", "この接続では現在の操作を取得できません。設定後にイヤホンでお試しください。", "현재 연결로는 동작을 읽을 수 없습니다. 설정 후 이어폰에서 확인하세요.");
            add("耳机偏好", "耳機偏好", "Earbud preferences", "イヤホン設定", "이어폰 환경 설정");
            add("双设备连接状态", "雙裝置連線狀態", "Dual connection", "2台接続の状態", "듀얼 연결 상태");
            add("提示音等级", "提示音等級", "Tone volume", "通知音レベル", "알림음 크기");
            add("耳机语音语言", "耳機語音語言", "Voice prompts", "音声案内の言語", "음성 안내 언어");
            add("中文", "中文", "Chinese", "中国語", "중국어");
            add("英语", "英語", "English", "英語", "영어");
            add("多设备连接", "多裝置連線", "Multipoint", "マルチポイント", "멀티포인트");
            add("关闭并使用 AAC / SBC", "關閉並使用 AAC / SBC", "Off (AAC / SBC)", "オフ (AAC / SBC)", "끄기 (AAC / SBC)");
            add("空间音频模式", "空間音訊模式", "Spatial mode", "空間モード", "공간 모드");
            add("头部跟踪", "頭部追蹤", "Head tracking", "頭部追跡", "헤드 트래킹");
            add("固定", "固定", "Fixed", "固定", "고정");
            add("空间音效", "空間音效", "Spatial effects", "空間音響効果", "공간 음향 효과");
            add("电视", "電視", "TV", "テレビ", "TV");
            add("音乐", "音樂", "Music", "音楽", "음악");
            add("电影", "電影", "Movies", "映画", "영화");
            add("游戏", "遊戲", "Games", "ゲーム", "게임");
            add("头部动作控制", "頭部動作控制", "Head gestures", "頭の動きで操作", "머리 동작 제어");
            add("自适应佩戴", "自適應配戴", "Adaptive fit", "装着自動調整", "맞춤 착용");
            add("轻拍控制", "輕拍控制", "Tap controls", "タップ操作", "탭 제어");
            add("开启会切换耳机的音频连接模式，关闭会切回 AAC / SBC。", "開啟會切換耳機音訊連線模式，關閉會切回 AAC / SBC。", "Turning this on changes the audio mode. Turning it off restores AAC / SBC.", "オンにすると接続モードが変わり、オフにすると AAC / SBC に戻ります。", "켜면 오디오 연결 모드가 변경되고 끄면 AAC / SBC로 돌아갑니다.");
            add("降噪触控轮换 · 至少选两项", "降噪模式輪替 · 至少選兩項", "Select at least two noise modes", "切り替えるモードを2つ以上選択", "소음 모드 2개 이상 선택");
            add("请至少选择两种轮换模式", "請至少選擇兩種輪替模式", "Choose at least two modes", "モードを2つ以上選んでください", "모드를 두 개 이상 선택하세요");
            add("当前耳机不支持此设置，请检查连接后重试", "耳機不支援此設定，請檢查連線後重試", "Setting unavailable. Check the connection and retry.", "設定できません。接続を確認して再試行してください。", "지원되지 않는 설정입니다. 연결 확인 후 다시 시도하세요.");
            add("发送失败，请检查连接后重试", "傳送失敗，請檢查連線後重試", "Send failed. Check the connection and retry.", "送信失敗。接続を確認して再試行してください。", "전송 실패. 연결 확인 후 다시 시도하세요.");
            add("个性化显示", "個人化顯示", "Appearance", "表示設定", "표시 설정");
            add("耳机昵称", "耳機暱稱", "Nickname", "ニックネーム", "이어폰 별명");
            add("配色方案", "配色方案", "Color", "カラー", "색상");
            add("默认配色", "預設配色", "Default", "標準色", "기본 색상");
            add("缺省图", "預設圖", "Standard image", "標準画像", "기본 이미지");
            add("更新产品图与配色", "更新產品圖與配色", "Refresh images and colors", "製品画像と色を更新", "제품 이미지 및 색상 업데이트");
            add("正在更新产品图…", "正在更新產品圖…", "Updating images…", "画像を更新中…", "이미지 업데이트 중…");
            add("产品图已更新，可离线查看。", "產品圖已更新，可離線查看。", "Images updated and available offline.", "製品画像を更新しました。オフラインでも表示できます。", "업데이트한 이미지는 오프라인에서도 볼 수 있습니다.");
            add("产品图与配色已是最新。", "產品圖與配色已是最新。", "Images and colors are up to date.", "製品画像と色は最新です。", "제품 이미지와 색상이 최신 상태입니다.");
            add("更新失败，已保留原有产品图。", "更新失敗，已保留原有產品圖。", "Update failed. Previous images retained.", "更新できませんでした。元の画像を保持しています。", "업데이트 실패. 기존 이미지를 유지합니다.");
            add("选择设备配色", "選擇裝置配色", "Choose device color", "デバイスの色を選択", "기기 색상 선택");
            add("昵称和配色会同步显示在设备首页，仅保存在本机。", "暱稱和配色會顯示在裝置首頁，僅儲存在本機。", "Your nickname and color appear on the Device tab and are saved only on this phone.", "名前と色はデバイス画面にも反映され、この端末だけに保存されます。", "별명과 색상은 기기 탭에도 표시되며 이 휴대폰에만 저장됩니다.");
            add("午夜色", "午夜色", "Midnight", "ミッドナイト", "미드나이트");
            add("冰川银", "冰川銀", "Glacier silver", "アイスシルバー", "빙하 실버");
            add("青绿色", "青綠色", "Teal", "ティール", "청록색");
            add("秋暮灰", "秋暮灰", "Autumn gray", "秋のグレー", "가을 그레이");
            add("夏夜黑", "夏夜黑", "Night black", "ナイトブラック", "나이트 블랙");
            add("春岚粉", "春嵐粉", "Spring pink", "春色ピンク", "봄빛 핑크");
            add("太空灰", "太空灰", "Space gray", "スペースグレー", "스페이스 그레이");
            add("湖溪绿", "湖溪綠", "Lake green", "レイクグリーン", "레이크 그린");
            add("暮月粉", "暮月粉", "Dusk pink", "夕暮れピンク", "노을 핑크");
            add("浅蓝色", "淺藍色", "Light blue", "ライトブルー", "하늘색");
            add("紫色", "紫色", "Purple", "パープル", "보라색");
            add("炭黑", "炭黑", "Carbon black", "カーボンブラック", "카본 블랙");
            add("芽灰", "芽灰", "Bud gray", "若葉グレー", "새싹 그레이");
            add("柔蓝", "柔藍", "Soft blue", "ソフトブルー", "소프트 블루");
            add("皓月黑", "皓月黑", "Moonlight black", "ムーンブラック", "문라이트 블랙");
            add("荧雾白", "熒霧白", "Misty white", "ミストホワイト", "미스트 화이트");
            add("冰川蓝", "冰川藍", "Glacier blue", "アイスブルー", "빙하 블루");
            add("最近连接", "最近連線", "Recent devices", "最近の接続", "최근 연결");
            add("暂无连接记录。成功连接耳机后，可在这里快速重连。", "尚無連線記錄。連接耳機後，可在這裡快速重新連線。", "Once connected, your earbuds will appear here for quick reconnection.", "接続したイヤホンがここに表示され、すぐに再接続できます。", "이어폰을 연결하면 여기에 표시되어 빠르게 다시 연결할 수 있습니다.");
            add("收起", "收合", "Show less", "折りたたむ", "접기");
            add("删除连接记录？", "刪除連線記錄？", "Remove from history?", "接続履歴を削除しますか？", "연결 기록을 삭제할까요?");
            add("型号图鉴", "型號圖鑑", "Model guide", "モデル一覧", "모델 보기");
            add("点选型号，离线查看配色和连接方式。", "點選型號，離線查看配色和連線方式。", "Tap a model to see colors and connection options offline.", "モデルを選ぶとオフラインで色と接続方法を確認できます。", "모델을 눌러 색상과 연결 방법을 오프라인에서 확인하세요.");
            add("暂无产品图片", "暫無產品圖片", "No product image", "製品画像なし", "제품 이미지 없음");
            add("入耳式，圆角耳柄上印有手写体 STAR RING。", "入耳式，圓角耳柄上印有手寫體 STAR RING。", "In-ear, with STAR RING in script on the rounded stems.", "丸みのある軸に手書き風の STAR RING ロゴがあるカナル型。", "둥근 기둥에 필기체 STAR RING 로고가 있는 커널형입니다.");
            add("半入耳式，带有 STAR JOY 字样和方形充电盒。", "半入耳式，帶有 STAR JOY 字樣和方形充電盒。", "Semi-in-ear, with STAR JOY lettering and a square case.", "STAR JOY ロゴと四角いケースが特徴のセミインイヤー型。", "STAR JOY 로고와 사각 케이스가 있는 세미 오픈형입니다.");
            add("耳夹式，两端圆润，中间由弧形桥连接。", "耳夾式，兩端圓潤，中間以弧形橋連接。", "Clip-on, with rounded ends joined by a curved bridge.", "丸い両端をアーチでつないだイヤーカフ型。", "둥근 양끝을 곡선으로 연결한 이어커프형입니다.");
            add("入耳式，可通过下方蓝牙名称识别码辨认 2026 款。", "入耳式，可用下方藍牙名稱識別碼辨認 2026 款。", "In-ear. Use the Bluetooth ID below to identify the 2026 model.", "カナル型。下の Bluetooth 識別子で 2026 年モデルを判別できます。", "커널형입니다. 아래 블루투스 식별자로 2026년 모델을 확인하세요.");
            add("入耳式，耳柄顶端有同心圆装饰。", "入耳式，耳柄頂端有同心圓裝飾。", "In-ear, with concentric rings at the top of each stem.", "軸の上部に同心円の飾りがあるカナル型。", "기둥 상단에 동심원 무늬가 있는 커널형입니다.");
            add("入耳式，充电盒正面印有 STAR RING。", "入耳式，充電盒正面印有 STAR RING。", "In-ear, with STAR RING on the front of the case.", "ケース正面に STAR RING ロゴがあるカナル型。", "케이스 앞면에 STAR RING 로고가 있는 커널형입니다.");
            add("耳挂式，弯曲的耳挂环绕耳廓。", "耳掛式，彎曲的耳掛環繞耳廓。", "Ear hooks curve around the outer ear.", "耳に沿って曲がるイヤーフック型。", "귓바퀴를 감싸는 이어후크형입니다.");
            add("半入耳式，左右耳柄分别标有 L 和 R。", "半入耳式，左右耳柄分別標有 L 和 R。", "Semi-in-ear, with stems marked L and R.", "左右の軸に L と R の表示があるセミインイヤー型。", "좌우 기둥에 L과 R 표시가 있는 세미 오픈형입니다.");
            add("头戴式，耳罩外侧印有 LIGHTYEAR。", "頭戴式，耳罩外側印有 LIGHTYEAR。", "Over-ear headphones with LIGHTYEAR on the earcups.", "イヤーカップ外側に LIGHTYEAR ロゴのあるヘッドホン。", "이어컵 바깥에 LIGHTYEAR 로고가 있는 헤드폰입니다.");
        }

        static void sound() {
            add("白噪声", "白噪音", "White noise", "白色雑音", "백색 소음");
            add("收藏", "收藏", "Save", "お気に入り", "찜");
            add("已收藏", "已收藏", "Saved", "登録済", "찜함");
            add("队列", "佇列", "Queue", "キュー", "재생목록");
            add("本地", "本機", "Local", "端末", "로컬");
            add("全部", "全部", "All", "すべて", "전체");
            add("水声", "水聲", "Water", "水音", "물소리");
            add("林野", "林野", "Woods", "森", "숲");
            add("静室", "靜室", "Indoors", "室内", "실내");
            add("窗边细雨", "窗邊細雨", "Rain at the window", "窓辺の小雨", "창가의 가랑비");
            add("远岸潮汐", "遠岸潮汐", "Distant waves", "遠い波音", "먼 바닷가의 파도");
            add("石间溪流", "石間溪流", "Rocky stream", "岩間のせせらぎ", "바위 사이 시냇물");
            add("松林晚风", "松林晚風", "Pine forest breeze", "松林の夕風", "솔숲의 저녁 바람");
            add("晨间鸟语", "晨間鳥語", "Morning birds", "朝のさえずり", "아침 새소리");
            add("壁炉微火", "壁爐微火", "Fireplace", "暖炉の火", "벽난로 불소리");
            add("纯白噪声", "純白噪音", "Pure white noise", "ホワイトノイズ", "순수 백색 소음");
            add("上一首", "上一首", "Previous", "前へ", "이전");
            add("下一首", "下一首", "Next", "次へ", "다음");
            add("混音", "混音", "Mix", "ミックス", "믹스");
            add("睡眠定时", "睡眠定時", "Sleep timer", "タイマー", "취침 타이머");
            add("单曲循环", "單曲循環", "Repeat one", "1曲リピート", "한 곡 반복");
            add("列表循环", "清單循環", "Repeat all", "全曲リピート", "전체 반복");
            add("顺序播放", "依序播放", "In order", "順番に再生", "순서대로");
            add("声音库", "聲音庫", "Sound library", "サウンド一覧", "사운드 보관함");
            add("添加声音", "新增聲音", "Add sounds", "サウンドを追加", "사운드 추가");
            add("导入本地音频", "匯入本機音訊", "Import audio", "音声を取り込む", "오디오 가져오기");
            add("在线白噪声", "線上白噪音", "Online sounds", "オンライン音源", "온라인 사운드");
            add("导入后可离线播放，单个文件不超过 128 MB。", "匯入後可離線播放，每個檔案上限 128 MB。", "Play offline after import. Up to 128 MB per file.", "取り込み後はオフライン再生可能です。1ファイル最大 128 MB。", "가져온 후 오프라인 재생 가능. 파일당 최대 128 MB.");
            add("本地音频", "本機音訊", "Local audio", "端末の音声", "로컬 오디오");
            add("队列为空", "佇列是空的", "Queue empty", "キューは空です", "재생목록이 비었습니다");
            add("从声音库选一首开始播放", "從聲音庫選一首開始播放", "Choose a sound from the library", "一覧から音を選んでください", "보관함에서 사운드를 선택하세요");
            add("就绪 · 点播放开始聆听", "已就緒 · 點播放開始聆聽", "Ready · Tap Play to listen", "準備完了 · 再生をタップ", "준비 완료 · 재생을 누르세요");
            add("睡眠定时已结束", "睡眠定時已結束", "Sleep timer ended", "タイマー終了", "취침 타이머 종료");
            add("队列播放完毕", "佇列播放完畢", "End of queue", "再生終了", "재생목록 종료");
            add("已暂停", "已暫停", "Paused", "一時停止中", "일시 정지됨");
            add("关闭定时", "關閉定時", "Turn off timer", "タイマーをオフ", "타이머 끄기");
            add("叠加背景声 · 最多两种", "疊加背景聲 · 最多兩種", "Mix up to two background sounds", "背景音を2つまで追加", "배경음 최대 2개 선택");
            add("请先取消一种背景声", "請先取消一種背景聲", "Remove a background sound first", "先に背景音を1つ解除してください", "배경음을 하나 해제하세요");
            add("编辑", "編輯", "Edit", "編集", "편집");
            add("更多", "更多", "More", "詳細", "더보기");
            add("点声音旁的「收藏」即可在这里找到它。", "點聲音旁的「收藏」即可在這裡找到它。", "Tap Save next to a sound to find it here.", "お気に入りに追加した音がここに表示されます。", "사운드 옆의 찜을 누르면 여기에 표시됩니다.");
            add("队列为空，可在「更多」中添加声音。", "佇列是空的，可在「更多」中新增聲音。", "Queue empty. Tap More to add sounds.", "キューは空です。「詳細」から追加できます。", "재생목록이 비었습니다. 더보기에서 추가하세요.");
            add("还没有本地音频，可在下方导入。", "尚無本機音訊，可在下方匯入。", "No local audio yet. Import files below.", "端末の音声は下から取り込めます。", "로컬 오디오가 없습니다. 아래에서 가져오세요.");
            add("加入播放队列", "加入播放佇列", "Add to queue", "キューに追加", "재생목록에 추가");
            add("在队列中上移", "在佇列中上移", "Move up", "上に移動", "위로 이동");
            add("在队列中下移", "在佇列中下移", "Move down", "下に移動", "아래로 이동");
            add("移出播放队列", "移出播放佇列", "Remove from queue", "キューから削除", "재생목록에서 제거");
            add("删除本地副本", "刪除本機副本", "Delete local copy", "端末のコピーを削除", "로컬 사본 삭제");
            add("将删除应用中的音频副本，并移出队列与收藏。源文件会保留。", "將刪除應用程式內的音訊副本，並從佇列和收藏移除。原始檔案會保留。", "This removes the app copy from your queue and saved sounds. The original file is kept.", "アプリ内のコピーを削除し、キューとお気に入りから外します。元のファイルは残ります。", "앱의 사본을 삭제하고 재생목록과 찜에서 제거합니다. 원본 파일은 유지됩니다.");
            add("删除失败，请在更多菜单中重试", "刪除失敗，請在更多選單中重試", "Delete failed. Retry from More.", "削除できません。「詳細」から再試行してください。", "삭제 실패. 더보기에서 다시 시도하세요.");
            add("无法打开文件选择器，请稍后重新导入。", "無法開啟檔案選擇器，請稍後重新匯入。", "Cannot open file picker. Try importing again later.", "ファイルを選択できません。後でもう一度取り込んでください。", "파일 선택기를 열 수 없습니다. 나중에 다시 가져오세요.");
            add("无法读取所选文件，请重新导入。", "無法讀取所選檔案，請重新匯入。", "Cannot read file. Try importing again.", "ファイルを読めません。再度取り込んでください。", "파일을 읽을 수 없습니다. 다시 가져오세요.");
            add("正在获取官方白噪声分类和列表…", "正在取得官方白噪音分類與清單…", "Loading online sounds…", "オンライン音源を取得中…", "온라인 사운드 불러오는 중…");
            add("暂无可用的在线音频，可稍后重试或播放内置声音。", "暫無線上音訊，請稍後重試或播放內建聲音。", "No online sounds available. Retry later or play a built-in sound.", "オンライン音源がありません。後で再試行するか内蔵音を再生してください。", "온라인 사운드가 없습니다. 나중에 다시 시도하거나 내장 사운드를 재생하세요.");
            add("选中的音频会下载到本地声音库。", "選取的音訊會下載至本機聲音庫。", "Selected audio downloads to your library.", "選んだ音源を端末に保存します。", "선택한 사운드가 보관함에 다운로드됩니다.");
            add("选择要下载的白噪声", "選擇要下載的白噪音", "Choose a sound to download", "ダウンロードする音を選択", "다운로드할 소리 선택");
            add("官方声音库暂不可用，请点「在线白噪声」重试。", "官方聲音庫暫時無法使用，請點「線上白噪音」重試。", "Library unavailable. Tap Online sounds to retry.", "取得できません。「オンライン音源」で再試行してください。", "보관함을 열 수 없습니다. 온라인 사운드를 눌러 다시 시도하세요.");
            add("正在导入音频…", "正在匯入音訊…", "Importing audio…", "音声を取り込み中…", "오디오 가져오는 중…");
            add("正在下载音频…", "正在下載音訊…", "Downloading audio…", "音声をダウンロード中…", "오디오 다운로드 중…");
            add("已加入本地声音库和播放队列，点名称播放。", "已加入本機聲音庫與播放佇列，點名稱播放。", "Added to library and queue. Tap the title to play.", "一覧とキューに追加しました。タイトルをタップして再生できます。", "보관함과 재생목록에 추가했습니다. 제목을 눌러 재생하세요.");
            add("导入失败，请选择不超过 128 MB 的可播放音频重试。", "匯入失敗，請選擇不超過 128 MB 的可播放音訊重試。", "Import failed. Choose playable audio up to 128 MB.", "取り込み失敗。再生可能な 128 MB 以下の音声を選んでください。", "가져오기 실패. 재생 가능한 128 MB 이하 오디오를 선택하세요.");
            add("下载失败，请检查网络或选择其他在线音频重试（上限 32 MB）。", "下載失敗，請檢查網路或改選其他音訊（上限 32 MB）。", "Download failed. Check the network or try another sound (32 MB max).", "ダウンロード失敗。通信を確認するか別の音源を選んでください（上限 32 MB）。", "다운로드 실패. 네트워크를 확인하거나 다른 사운드를 선택하세요(최대 32 MB).");
            add("耳机已断开，播放已暂停", "耳機已斷線，播放已暫停", "Paused. Earbuds disconnected.", "接続が切れたため一時停止しました", "이어폰 연결이 끊겨 일시 정지했습니다");
            add("其他应用正在使用音频，已暂停", "其他應用程式正在使用音訊，已暫停", "Paused. Another app is using audio.", "他のアプリの音声を優先して一時停止しました", "다른 앱의 오디오 사용으로 일시 정지했습니다");
            add("无法获得音频焦点，请稍后点播放重试", "無法取得音訊焦點，請稍後點播放重試", "Audio busy. Tap Play to retry later.", "音声を使用できません。後で再生をタップしてください。", "오디오 사용 중. 잠시 후 재생을 누르세요.");
            add("正在准备声音…", "正在準備聲音…", "Preparing audio…", "再生準備中…", "재생 준비 중…");
            add("正在播放", "正在播放", "Playing", "再生中", "재생 중");
            add("音频无法播放，请点播放重试或换一首", "無法播放音訊，請點播放重試或換一首", "Cannot play. Retry or choose another sound.", "再生できません。再試行するか別の音を選んでください。", "재생할 수 없습니다. 다시 시도하거나 다른 소리를 선택하세요.");
        }

        static void recording() {
            add("手机麦克风", "手機麥克風", "Phone microphone", "スマホのマイク", "휴대폰 마이크");
            add("离开页面时自动停止并保存", "離開頁面時自動停止並儲存", "Stops and saves when you leave this page", "画面を離れると停止して保存します", "화면을 나가면 자동으로 중지하고 저장합니다");
            add("开始录音", "開始錄音", "Start recording", "録音開始", "녹음 시작");
            add("设备录音", "裝置錄音", "Device recordings", "デバイスの録音", "기기 녹음");
            add("连接支持录音的耳机后，可接收设备推送。", "連接支援錄音的耳機後，可接收裝置傳送的錄音。", "Connect compatible earbuds to receive recordings.", "録音対応のイヤホンを接続すると録音を受信できます。", "녹음을 지원하는 이어폰을 연결하면 녹음을 받을 수 있습니다.");
            add("开启接收", "開始接收", "Start receiving", "受信開始", "수신 시작");
            add("暂停接收", "暫停接收", "Pause receiving", "受信を一時停止", "수신 일시 정지");
            add("已暂停接收，未完成的分片已取消。", "已暫停接收，未完成的片段已取消。", "Paused. Incomplete transfers canceled.", "受信を一時停止し、未完了の転送を中止しました。", "수신 일시 정지. 미완료 전송을 취소했습니다.");
            add("等待设备推送录音，收到后自动保存到本地。", "等待裝置傳送錄音，收到後自動儲存至本機。", "Waiting for recordings. They will be saved automatically.", "録音を待機中。受信後に自動保存します。", "녹음 수신 대기 중. 수신 후 자동 저장됩니다.");
            add("本地录音", "本機錄音", "Local recordings", "端末の録音", "로컬 녹음");
            add("导入音频", "匯入音訊", "Import audio", "音声を取り込む", "오디오 가져오기");
            add("请允许麦克风权限，再点开始录音。可在系统设置中授权。", "請在系統設定中允許麥克風權限，再點開始錄音。", "Allow microphone access in system settings, then tap Start recording.", "システム設定でマイクを許可してから録音開始をタップしてください。", "시스템 설정에서 마이크 권한을 허용한 후 녹음 시작을 누르세요.");
            add("停止并保存", "停止並儲存", "Stop and save", "停止して保存", "중지 및 저장");
            add("正在准备麦克风…", "正在準備麥克風…", "Preparing microphone…", "マイクを準備中…", "마이크 준비 중…");
            add("麦克风尚未就绪，已取消录音。", "麥克風尚未就緒，已取消錄音。", "Recording canceled. Microphone not ready.", "マイクの準備ができず録音を中止しました。", "마이크가 준비되지 않아 녹음을 취소했습니다.");
            add("录音中 · 离开页面时自动保存", "錄音中 · 離開頁面時自動儲存", "Recording · Auto-saves on exit", "録音中 · 画面を離れると自動保存", "녹음 중 · 화면을 나가면 자동 저장");
            add("麦克风不可用，请检查权限或关闭占用麦克风的应用后重试。", "麥克風無法使用，請檢查權限或關閉使用麥克風的應用程式後重試。", "Microphone unavailable. Check permissions or close other recording apps and retry.", "マイクが使えません。権限を確認するか使用中のアプリを閉じて再試行してください。", "마이크를 사용할 수 없습니다. 권한을 확인하거나 사용 중인 앱을 닫고 다시 시도하세요.");
            add("正在保存…", "正在儲存…", "Saving…", "保存中…", "저장 중…");
            add("手机", "手機", "Phone", "スマホ", "휴대폰");
            add("已保存到本地录音", "已儲存至本機錄音", "Saved to local recordings", "端末に録音を保存しました", "로컬 녹음에 저장했습니다");
            add("未能保存，请检查剩余空间或延长录音后重试。", "無法儲存，請檢查剩餘空間或延長錄音後重試。", "Save failed. Check free space or record for longer.", "保存失敗。空き容量を確認するか、長めに録音してください。", "저장 실패. 여유 공간을 확인하거나 더 길게 녹음하세요.");
            add("接收超时，请重新推送录音。", "接收逾時，請重新傳送錄音。", "Transfer timed out. Resend the recording.", "受信時間切れ。録音を再送してください。", "수신 시간 초과. 녹음을 다시 보내세요.");
            add("未连接设备 · 手机录音和本地文件可用", "未連接裝置 · 可使用手機錄音和本機檔案", "Disconnected · Phone recording and local files available", "未接続 · スマホ録音と端末のファイルは利用できます", "연결 안 됨 · 휴대폰 녹음과 로컬 파일 사용 가능");
            add("当前连接协议不支持设备录音传输", "目前的連線協定不支援裝置錄音傳輸", "This protocol cannot transfer recordings", "この接続方式では録音を転送できません", "현재 프로토콜은 녹음 전송을 지원하지 않습니다");
            add("等待设备上报存储信息和录音列表", "等待裝置回報儲存資訊和錄音清單", "Waiting for storage info and recording list", "容量情報と録音一覧を待機中", "저장 공간 정보와 녹음 목록 대기 중");
            add("收到完整录音后自动保存到本地。", "收到完整錄音後自動儲存至本機。", "Recordings save automatically once received.", "受信完了後に自動保存します。", "녹음 수신이 끝나면 자동 저장됩니다.");
            add("接收数据过多，请稍后重新推送。", "接收資料過多，請稍後重新傳送。", "Too much data. Resend later.", "データが多すぎます。後で再送してください。", "데이터가 너무 많습니다. 나중에 다시 보내세요.");
            add("正在接收设备录音…", "正在接收裝置錄音…", "Receiving recording…", "録音を受信中…", "녹음 수신 중…");
            add("正在校验并保存设备录音…", "正在驗證並儲存裝置錄音…", "Verifying and saving recording…", "録音の検証と保存中…", "녹음 확인 및 저장 중…");
            add("设备录音已保存", "裝置錄音已儲存", "Device recording saved", "デバイスの録音を保存しました", "기기 녹음 저장됨");
            add("录音已保存 · 等待下一次推送", "錄音已儲存 · 等待下次傳送", "Saved · Waiting for next recording", "保存完了 · 次の録音を待機中", "저장 완료 · 다음 녹음 대기 중");
            add("设备录音无法保存，请检查格式和存储空间后重新推送。", "裝置錄音無法儲存，請檢查格式與儲存空間後重傳。", "Save failed. Check the format and free space, then resend.", "保存失敗。形式と空き容量を確認して再送してください。", "저장 실패. 형식과 여유 공간을 확인하고 다시 보내세요.");
            add("录音分片缺失或无效，请开启接收后重新推送。", "錄音片段缺失或無效，請開啟接收後重傳。", "Missing or invalid audio. Start receiving and resend.", "録音データに不備があります。受信開始後に再送してください。", "녹음 데이터 오류. 수신을 시작하고 다시 보내세요.");
            add("读取失败，点击重试", "讀取失敗，點選重試", "Read failed. Tap to retry.", "読み込み失敗。タップで再試行", "읽기 실패. 눌러서 다시 시도");
            add("暂无录音。录制或导入音频后，可在这里播放和导出。", "尚無錄音。錄製或匯入音訊後，可在這裡播放和匯出。", "No recordings yet. Record or import audio to play and export it here.", "録音はありません。録音や取り込み後、ここで再生・書き出しができます。", "녹음이 없습니다. 녹음하거나 가져온 오디오를 여기서 재생하고 내보낼 수 있습니다.");
            add("导出", "匯出", "Export", "書き出す", "내보내기");
            add("导出录音", "匯出錄音", "Export recording", "録音の書き出し", "녹음 내보내기");
            add("保留原格式", "保留原格式", "Keep original format", "元の形式のまま", "원본 형식 유지");
            add("WAV 转换失败，请检查空间或选择原格式。", "WAV 轉換失敗，請檢查空間或選擇原格式。", "WAV conversion failed. Check free space or keep the original format.", "WAV 変換に失敗しました。空き容量を確認するか元の形式を選択してください。", "WAV 변환 실패. 여유 공간을 확인하거나 원본 형식을 선택하세요.");
            add("显示更多", "顯示更多", "Show more", "もっと見る", "더 보기");
            add("删除本地录音？", "刪除本機錄音？", "Delete local recording?", "端末の録音を削除しますか？", "로컬 녹음을 삭제할까요?");
            add("已删除本地副本", "已刪除本機副本", "Local copy deleted", "コピーを削除しました", "로컬 사본 삭제됨");
            add("删除失败，请重试。", "刪除失敗，請重試。", "Delete failed. Try again.", "削除失敗。再試行してください。", "삭제 실패. 다시 시도하세요.");
            add("请先停止录音并等待保存完成。", "請先停止錄音並等候儲存完成。", "Stop recording and wait for it to save.", "録音を停止して保存完了をお待ちください。", "녹음을 중지하고 저장이 끝날 때까지 기다리세요.");
            add("无法打开系统文件选择器，请检查后重试。", "無法開啟系統檔案選擇器，請檢查後重試。", "Cannot open file picker. Check settings and retry.", "ファイル選択を開けません。設定を確認して再試行してください。", "파일 선택기를 열 수 없습니다. 설정을 확인하고 다시 시도하세요.");
            add("文件选择已失效，请重新选择。", "檔案選擇已失效，請重新選擇。", "Selection expired. Choose the file again.", "もう一度ファイルを選んでください。", "선택이 만료되었습니다. 파일을 다시 선택하세요.");
            add("正在导入…", "正在匯入…", "Importing…", "取り込み中…", "가져오는 중…");
            add("正在导出…", "正在匯出…", "Exporting…", "書き出し中…", "내보내는 중…");
            add("已导入本地录音", "已匯入本機錄音", "Imported to local recordings", "端末に取り込みました", "로컬 녹음에 가져왔습니다");
            add("导出完成", "匯出完成", "Export complete", "書き出し完了", "내보내기 완료");
            add("导入失败，请选择 256 MB 以内的有效音频后重试。", "匯入失敗，請選擇 256 MB 以內的有效音訊重試。", "Import failed. Choose valid audio up to 256 MB.", "取り込み失敗。256 MB 以下の有効な音声を選んでください。", "가져오기 실패. 유효한 256 MB 이하 오디오를 선택하세요.");
            add("导出失败，请检查存储空间或更换目录重试。", "匯出失敗，請檢查儲存空間或更換資料夾重試。", "Export failed. Check free space or try another folder.", "書き出し失敗。空き容量を確認するか他のフォルダを選んでください。", "내보내기 실패. 여유 공간을 확인하거나 다른 폴더를 선택하세요.");
            add("音频", "音訊", "Audio", "音声", "오디오");
            add("导入", "匯入", "Import", "取り込み", "가져오기");
            add("当前无法播放，请稍后重试。", "目前無法播放，請稍後重試。", "Cannot play now. Try later.", "再生できません。後で再試行してください。", "지금 재생할 수 없습니다. 나중에 다시 시도하세요.");
            add("播放失败，请检查文件格式后重试，或导出到其他播放器。", "播放失敗，請檢查檔案格式後重試，或匯出至其他播放器。", "Playback failed. Check the format or export to another player.", "再生失敗。形式を確認するか他のプレーヤーに書き出してください。", "재생 실패. 형식을 확인하거나 다른 플레이어로 내보내세요.");
            add("空闲", "閒置", "Idle", "待機中", "대기 중");
            add("音视频录音", "影音錄音", "Media recording", "メディア録音", "미디어 녹음");
            add("现场录音", "現場錄音", "Live recording", "現場録音", "현장 녹음");
            add("通话录音", "通話錄音", "Call recording", "通話録音", "통화 녹음");
        }

        static void services() {
            add("帮助与服务", "說明與服務", "Help & support", "ヘルプとサポート", "도움말 및 지원");
            add("配对帮助", "配對說明", "Pairing help", "ペアリング方法", "페어링 도움말");
            add("联系我们", "聯絡我們", "Contact us", "お問い合わせ", "문의하기");
            add("官方应用协议与隐私", "官方應用程式條款與隱私權", "Official app terms & privacy", "公式アプリの規約とプライバシー", "공식 앱 약관 및 개인정보");
            add("检查官方应用更新", "檢查官方應用程式更新", "Check official app updates", "公式アプリの更新を確認", "공식 앱 업데이트 확인");
            add("用户协议", "使用者條款", "User agreement", "利用規約", "이용 약관");
            add("隐私协议", "隱私權政策", "Privacy policy", "プライバシーポリシー", "개인정보 처리방침");
            add("个人信息收集清单", "個人資料蒐集清單", "Personal data collected", "収集する個人情報の一覧", "개인정보 수집 목록");
            add("第三方信息共享清单", "第三方資料分享清單", "Data shared with third parties", "第三者と共有する情報の一覧", "제3자 정보 공유 목록");
            add("版本信息不可用", "無法取得版本資訊", "Version unavailable", "バージョン不明", "버전 정보 없음");
            add("未检测到官方应用", "未偵測到官方應用程式", "Official app not found", "公式アプリが見つかりません", "공식 앱을 찾을 수 없습니다");
            add("官方应用有新版本", "官方應用程式有新版本", "Official app update available", "公式アプリの更新があります", "공식 앱 업데이트가 있습니다");
            add("已安装的官方应用版本较高", "已安裝的官方應用程式版本較高", "Installed app is newer", "インストール済みの方が新しいです", "설치된 앱이 더 최신입니다");
            add("官方应用已是最新版本", "官方應用程式已是最新版本", "Official app is up to date", "公式アプリは最新です", "공식 앱이 최신 버전입니다");
            add("请按耳机说明书让耳机进入配对模式，然后在「设备」页重新搜索。\n\n如果配对超时，请确认耳机仍处于配对模式，并检查手机的蓝牙和附近设备权限。", "請依照耳機說明書進入配對模式，再於「裝置」頁重新搜尋。\n\n若配對逾時，請確認仍在配對模式，並檢查手機的藍牙與附近裝置權限。", "Follow the earbud manual to enter pairing mode, then search again on the Device tab.\n\nIf pairing times out, check pairing mode, Bluetooth and Nearby devices permissions.", "説明書に従ってペアリングモードにし、デバイス画面で再検索してください。\n\n時間切れの場合は、ペアリングモードと Bluetooth、付近のデバイスの権限を確認してください。", "설명서에 따라 이어폰을 페어링 모드로 설정하고 기기 탭에서 다시 검색하세요.\n\n시간이 초과되면 페어링 모드와 블루투스 및 근처 기기 권한을 확인하세요.");
            add("无法打开官方服务页", "無法開啟官方服務頁面", "Cannot open support page", "サポートページを開けません", "지원 페이지를 열 수 없습니다");
            add("正在从官方服务获取内容…", "正在從官方服務取得內容…", "Loading official content…", "公式情報を取得中…", "공식 정보 불러오는 중…");
            add("请求超时，请检查网络后重试。", "請求逾時，請檢查網路後重試。", "Request timed out. Check the network and retry.", "時間切れ。通信を確認して再試行してください。", "요청 시간 초과. 네트워크를 확인하고 다시 시도하세요.");
            add("暂时无法获取官方内容，请检查网络或稍后重试。", "暫時無法取得官方內容，請檢查網路或稍後重試。", "Content unavailable. Check the network or try later.", "取得できません。通信を確認するか後で再試行してください。", "정보를 가져올 수 없습니다. 네트워크를 확인하거나 나중에 다시 시도하세요.");
            add("官方服务", "官方服務", "Official support", "公式サポート", "공식 지원");
        }

        static void firmware() {
            add("在线更新", "線上更新", "Online update", "オンライン更新", "온라인 업데이트");
            add("检查更新", "檢查更新", "Check for updates", "更新を確認", "업데이트 확인");
            add("下载并校验", "下載並驗證", "Download & verify", "ダウンロードと検証", "다운로드 및 검증");
            add("打开籁特易耳官方应用", "開啟籟特易耳官方應用程式", "Open official LEITEYRE app", "LEITEYRE 公式アプリを開く", "LEITEYRE 공식 앱 열기");
            add("设备未连接", "裝置未連線", "No device connected", "デバイス未接続", "연결된 기기 없음");
            add("未知设备", "未知裝置", "Unknown device", "不明なデバイス", "알 수 없는 기기");
            add("连接耳机后可查看固件版本", "連接耳機後可查看韌體版本", "Connect earbuds to see the firmware version.", "接続するとファームウェアのバージョンを確認できます。", "이어폰을 연결하면 펌웨어 버전을 볼 수 있습니다.");
            add("当前版本  设备尚未回报", "目前版本  裝置尚未回報", "Version not reported yet", "バージョン未取得", "버전 정보 수신 대기 중");
            add("请先连接耳机", "請先連接耳機", "Connect earbuds first", "イヤホンを接続してください", "먼저 이어폰을 연결하세요");
            add("无法识别设备型号", "無法辨識裝置型號", "Unrecognized model", "機種を識別できません", "모델을 인식할 수 없습니다");
            add("尚未检查更新", "尚未檢查更新", "Updates not checked yet", "更新未確認", "업데이트 확인 전");
            add("连接可识别的设备后，可查询厂商发布的版本和更新说明。", "連接可辨識的裝置後，可查詢廠商發布的版本和更新說明。", "Connect a recognized device to check versions and release notes.", "対応デバイスを接続するとバージョンと更新内容を確認できます。", "지원 기기를 연결하면 버전과 업데이트 내용을 확인할 수 있습니다.");
            add("官方 3.2.1 未为此型号开放固件升级。可在最新版官方应用中确认是否已开放。", "官方 3.2.1 未開放此型號的韌體更新。請在最新版官方應用程式確認。", "The official 3.2.1 app has no updates for this model. Check the latest official app for support.", "公式アプリ 3.2.1 ではこの機種の更新に対応していません。最新版で確認してください。", "공식 앱 3.2.1은 이 모델의 업데이트를 지원하지 않습니다. 최신 공식 앱에서 확인하세요.");
            add("本页只检查版本和下载内容。请先断开此处的连接，再到官方应用连接耳机，重新检查并完成升级。官方应用会自行下载固件。", "此頁僅檢查版本與下載內容。請先中斷連線，再用官方應用程式連接耳機，重新檢查並完成更新。官方應用程式會自行下載韌體。", "This page checks versions and downloads only. Disconnect here, then connect in the official app and check again to update. It downloads its own firmware.", "ここではバージョンとダウンロード内容のみ確認できます。接続を切り、公式アプリで再接続して更新を確認してください。公式アプリが改めてダウンロードします。", "이 페이지는 버전과 다운로드만 확인합니다. 연결을 끊고 공식 앱에서 이어폰을 연결한 뒤 다시 확인해 업데이트하세요. 공식 앱이 펌웨어를 직접 다운로드합니다.");
            add("当前版本无法比较", "無法比較目前版本", "Cannot compare versions", "比較できません", "버전 비교 불가");
            add("与当前版本一致", "與目前版本相同", "Up to date", "最新です", "최신 버전");
            add("当前版本较高", "目前版本較高", "Installed version is newer", "現在の方が新しいです", "현재 버전이 더 높음");
            add("发现新版本", "發現新版本", "Update available", "新しいバージョンがあります", "새 버전 발견");
            add("厂商未提供更新说明", "廠商未提供更新說明", "No release notes provided", "更新内容の記載なし", "업데이트 설명 없음");
            add("正在下载并校验…", "正在下載並驗證…", "Downloading and verifying…", "ダウンロードと検証中…", "다운로드 및 검증 중…");
            add("正在查询厂商版本…", "正在查詢廠商版本…", "Checking for updates…", "更新を確認中…", "업데이트 확인 중…");
            add("下载内容与厂商校验值一致", "下載內容符合廠商檢查碼", "Download matches the vendor checksum", "配布元のチェックサムと一致しました", "제조사 체크섬과 일치합니다");
            add("重新下载并校验", "重新下載並驗證", "Download & verify again", "再ダウンロードして検証", "다시 다운로드 및 검증");
            add("厂商暂未提供此型号的公开固件", "廠商尚未提供此型號的公開韌體", "No public firmware for this model yet", "この機種のファームウェアは未公開です", "이 모델의 공개 펌웨어가 없습니다");
            add("已获取厂商发布信息", "已取得廠商發布資訊", "Release details received", "公開情報を取得しました", "배포 정보 수신 완료");
            add("重新检查", "重新檢查", "Check again", "再確認", "다시 확인");
            add("连接超时，请重试。", "連線逾時，請重試。", "Connection timed out. Retry.", "接続時間切れ。再試行してください。", "연결 시간 초과. 다시 시도하세요.");
            add("请求失败，请检查网络后重试。", "請求失敗，請檢查網路後重試。", "Request failed. Check the network and retry.", "通信を確認して再試行してください。", "요청 실패. 네트워크를 확인하고 다시 시도하세요.");
            add("重试下载", "重試下載", "Retry download", "再ダウンロード", "다운로드 재시도");
            add("重试检查", "重試檢查", "Retry check", "再確認", "다시 확인");
            add("无法打开官方应用，请安装或启用籁特易耳后重试。", "無法開啟官方應用程式，請安裝或啟用籟特易耳後重試。", "Install or enable the official LEITEYRE app and retry.", "LEITEYRE 公式アプリをインストールまたは有効化して再試行してください。", "LEITEYRE 공식 앱을 설치하거나 사용 설정한 후 다시 시도하세요.");
        }

        static void templates() {
            String codec = "(AAC/SBC|LDAC|LHDC|LDAC\\+LHDC|LC3|aptX(?: HD| Adaptive)?|codec_[0-9]+|—)";
            String protocol = "(F8|RS Common(?: V2)?|ZT)";
            String mac = "(?:[a-fA-F0-9]{2}:){5}[a-fA-F0-9]{2}";
            String battery = "(—|[0-9]+%)(\\(充\\))?";
            add("(充)", "(充)", " ↑", " ↑", " ↑");
            rule("文件格式和传输校验通过，未验证厂商签名。\n", "JLUFW 镜像 ([0-9]+) 字节 · Loader CRC16 × ([0-9]+)\nSHA-256\n([A-Fa-f0-9]+)",
                    "格式和傳輸校驗通過，未驗證廠商簽章。\nJLUFW 映像 $1 位元組 · Loader CRC16 × $2\nSHA-256\n$3",
                    "Format and transfer verified. Vendor signature unverified.\nJLUFW image, $1 bytes · Loader CRC16 × $2\nSHA-256\n$3",
                    "形式と転送を確認済み。署名は未確認です。\nJLUFW イメージ $1 バイト · Loader CRC16 × $2\nSHA-256\n$3",
                    "형식과 전송 확인 완료. 서명 미확인.\nJLUFW 이미지 $1바이트 · Loader CRC16 × $2\nSHA-256\n$3");
            rule("左耳 ", battery + "   右耳 " + battery + "   充电仓 " + battery, "左耳 $1@2   右耳 $3@4   充電盒 $5@6", "L $1@2   R $3@4   Case $5@6", "左 $1@2   右 $3@4   ケース $5@6", "왼쪽 $1@2   오른쪽 $3@4   케이스 $5@6");
            rule("文件格式和传输校验通过，未验证厂商签名。\n", "(AB|BES|JLUFW) 镜像 ([0-9]+) 字节(?:，(?:整包 (CRC32)|(?:MD5 前 4 字节)) ([0-9A-Fa-f]+))?\nSHA-256\n([A-Fa-f0-9]+)", "格式和傳輸校驗通過，未驗證廠商簽章。\n$1 映像 $2 位元組 $3 $4\nSHA-256\n$5", "Format and transfer verified. Vendor signature unverified.\n$1 image, $2 bytes $3 $4\nSHA-256\n$5", "形式と転送を確認済み。署名は未確認です。\n$1 イメージ $2 バイト $3 $4\nSHA-256\n$5", "형식과 전송 확인 완료. 서명 미확인.\n$1 이미지 $2바이트 $3 $4\nSHA-256\n$5");
            rule("模式：", "(\\S+)    高品质音频：" + codec + "    音效：(\\S+)", "模式：@1    音訊：$2    音效：@3", "Mode: @1    Codec: $2    EQ: @3", "モード：@1    音声：$2    EQ：@3", "모드: @1    코덱: $2    EQ: @3");
            rule("降噪强度：", "([0-9]+|—)", "降噪強度：$1", "ANC level: $1", "ノイキャン強度：$1", "소음 차단 강도: $1");
            rule("通透强度：", "([0-9]+|—)", "通透強度：$1", "Ambient level: $1", "外音取込レベル：$1", "주변음 강도: $1");
            rule("固件版本：", "(.+)", "韌體版本：$1", "Firmware: $1", "ファームウェア：$1", "펌웨어: $1");
            rule("当前协议：", "(未连接|F8|RS Common(?: V2)?|ZT) · 单耳可直接操作", "目前協定：@1 · 可單耳操作", "Protocol: @1 · Single earbud supported", "接続方式：@1 · 片耳操作可", "프로토콜: @1 · 한쪽만 사용 가능");
            rule("耳机当前设置  ·  ", codec, "耳機目前設定  ·  $1", "Current codec  ·  $1", "現在の設定  ·  $1", "현재 코덱  ·  $1");
            rule("正在确认切换至 ", codec, "正在確認切換至 $1", "Checking switch to $1", "$1 への変更を確認中", "$1 전환 확인 중");
            rule("耳机已回报 ", codec, "耳機已回報 $1", "Earbuds reported $1", "イヤホンの応答：$1", "이어폰 응답: $1");
            rule("重连后耳机回报 ", codec + "，目标协议未生效", "重新連線後耳機回報 $1，未套用目標編碼", "Reconnected with $1. Codec change failed.", "再接続後も $1 です。変更されませんでした。", "다시 연결 후 $1 상태입니다. 코덱이 변경되지 않았습니다.");
            rule("切换协议至 ", codec + "，设备将自动重启，请确认是否继续切换？", "切換至 $1 會自動重新啟動裝置，是否繼續？", "Switching to $1 restarts the device. Continue?", "$1 に切り替えると再起動します。続けますか？", "$1 전환 시 기기가 재시작됩니다. 계속할까요?");
            add("切换协议至 LDAC，设备将自动重启，请确认是否继续切换？\n\n*LDAC 模式下可能出现严重卡顿现象", "切換至 LDAC 會自動重新啟動裝置，是否繼續？\n\n*LDAC 可能導致嚴重卡頓。", "Switching to LDAC restarts the device. Continue?\n\n*LDAC may cause severe stuttering.", "LDAC に切り替えると再起動します。続けますか？\n\n*LDAC では音切れが多発する場合があります。", "LDAC 전환 시 기기가 재시작됩니다. 계속할까요?\n\n*LDAC에서는 소리가 심하게 끊길 수 있습니다.");
            rule("", codec + "   ·   配色", "$1   ·   配色", "$1   ·   Color", "$1   ·   カラー", "$1   ·   색상");
            rule("配色 ", "([0-9]+)", "配色 $1", "Color $1", "カラー $1", "색상 $1");
            rule("扫描失败（", "([0-9]+)）", "掃描失敗（$1）", "Scan failed ($1)", "検索失敗（$1）", "검색 실패 ($1)");
            rule("已列出配对设备（", "([0-9]+)）", "已列出配對裝置（$1）", "Paired devices ($1)", "ペアリング済み（$1）", "페어링된 기기 ($1)");
            rule("正在连接 · ", protocol + " / (BLE|SPP)", "正在連線 · $1 / $2", "Connecting · $1 / $2", "接続中 · $1 / $2", "연결 중 · $1 / $2");
            rule("已连接 · ", "(BLE|SPP) · " + protocol, "已連線 · $1 · $2", "Connected · $1 · $2", "接続済み · $1 · $2", "연결됨 · $1 · $2");
            rule("连接出错：", "(.+)", "連線錯誤：$1", "Connection error: $1", "接続エラー：$1", "연결 오류: $1");
            rule("查看全部 ", "([0-9]+) 台设备", "查看全部 $1 台裝置", "Show all ($1)", "全 $1 台を表示", "전체 $1대 보기");
            rule("蓝牙名称识别码  ", "([A-F0-9 /]+)", "藍牙名稱識別碼  $1", "Bluetooth name ID  $1", "Bluetooth 名の識別子  $1", "블루투스 이름 식별자  $1");
            add("低功耗蓝牙（BLE）或经典蓝牙串口（SPP）", "低功耗藍牙（BLE）或傳統藍牙序列埠（SPP）", "BLE or Bluetooth Classic (SPP)", "BLE または従来の Bluetooth (SPP)", "BLE 또는 클래식 블루투스(SPP)");
            add("低功耗蓝牙（BLE）", "低功耗藍牙（BLE）", "Bluetooth LE (BLE)", "Bluetooth LE (BLE)", "저전력 블루투스(BLE)");
            rule("应用通过", "(低功耗蓝牙（BLE）(?:或经典蓝牙串口（SPP）)?)控制耳机，使用 " + protocol + " 协议。", "應用程式透過@1控制耳機，使用 $2 協定。", "The app controls the earbuds via @1 using $2.", "@1 を介して $2 でイヤホンを制御します。", "@1 연결에서 $2 프로토콜로 이어폰을 제어합니다.");
            add("上次选择的设备", "上次選取的裝置", "Last device", "前回のデバイス", "마지막 기기");
            add("自动选择", "自動選取", "Auto-selected", "自動選択", "자동 선택");
            add("已选择", "已選取", "Selected", "選択済み", "선택됨");
            add("  [已配对]", "  [已配對]", "  [Paired]", "  [ペア済み]", "  [페어링됨]");
            String detail = "(?:.+ · (?:F8|RS Common(?: V2)?|ZT) · )?";
            rule("", "(上次选择的设备|自动选择|已选择)：(.+\n" + mac + " · " + detail + ")(未识别|SPP 支持|仅 BLE)", "@1：$2@3", "@1: $2@3", "@1：$2@3", "@1: $2@3");
            rule("", "(.+?)(  \\[已配对\\])?(\n" + mac + "(?:   RSSI -?[0-9]+)?\n" + detail + ")(未识别|SPP 支持|仅 BLE)", "$1@2$3@4", "$1@2$3@4", "$1@2$3@4", "$1@2$3@4");
            rule("", "(.+\n" + mac + ")\n\n将清除这台设备的本地昵称和配色。若已连接，还会断开连接。", "$1\n\n將清除此裝置的本機暱稱和配色。若已連線，也會中斷連線。", "$1\n\nThis clears the local nickname and color and disconnects the device if connected.", "$1\n\n端末内の名前と色を削除し、接続中なら切断します。", "$1\n\n저장된 별명과 색상을 삭제하고 연결된 경우 연결을 끊습니다.");
            optionTemplates();
            mediaTemplates();
            versionTemplates();
        }

        static void optionTemplates() {
            add("读取按键映射", "讀取按鍵對應", "Read button mapping", "ボタン設定を取得", "버튼 설정 읽기");
            add("开启多设备连接", "開啟多裝置連線", "Enable multipoint", "マルチポイントをオン", "멀티포인트 켜기");
            add("关闭多设备连接", "關閉多裝置連線", "Disable multipoint", "マルチポイントをオフ", "멀티포인트 끄기");
            add("设置降噪触控轮换", "設定降噪模式輪替", "Set noise modes", "切替モードを設定", "소음 모드 설정");
            add("，请以耳机反馈为准", "，請以耳機回應為準", ". Check the earbuds for confirmation.", "。イヤホンの応答を確認してください。", ". 이어폰의 응답을 확인하세요.");
            rule("", "(读取耳机设置|读取按键映射|开启多设备连接|关闭多设备连接|设置降噪触控轮换)(，请以耳机反馈为准)", "@1@2", "@1@2", "@1@2", "@1@2");
            rule("", "(耳机语音语言|空间音频模式|空间音效|头部动作控制|自适应佩戴|轻拍控制) · (中文|英语|关闭|开启|头部跟踪|固定|电视|音乐|电影|游戏)(，请以耳机反馈为准)", "@1 · @2@3", "@1 · @2@3", "@1 · @2@3", "@1 · @2@3");
            rule("提示音等级 · ", "([0-5]) 级(，请以耳机反馈为准)", "提示音等級 · $1 級@2", "Tone volume · Level $1@2", "通知音レベル · $1@2", "알림음 크기 · $1단계@2");
            rule("", "([0-5]) 级", "$1 級", "Level $1", "レベル $1", "$1단계");
            rule("未知动作 ", "([0-9]+)", "未知動作 $1", "Action $1", "不明な操作 $1", "알 수 없는 동작 $1");
            String gesture = "(单击|双击|三击|长按)";
            rule("", "(左耳|右耳)" + gesture, "@1@2", "@1 · @2", "@1 · @2", "@1 · @2");
            rule("", "(左耳|右耳)轻拍 · " + gesture, "@1輕拍 · @2", "@1 tap · @2", "@1タップ · @2", "@1 탭 · @2");
            String action = "(?:，| · )(无作用|播放 / 暂停|上一曲|下一曲|增大音量|降低音量|游戏模式|语音助手|降噪控制|未回报)(，请以耳机反馈为准)?";
            rule("", "(左耳|右耳)" + gesture + action, "@1@2 · @3@4", "@1 · @2 · @3@4", "@1 · @2 · @3@4", "@1 · @2 · @3@4");
            rule("", "(左耳|右耳)轻拍 · " + gesture + action, "@1輕拍 · @2 · @3@4", "@1 tap · @2 · @3@4", "@1タップ · @2 · @3@4", "@1 탭 · @2 · @3@4");
            // DeviceOptions builds the cycle label in mask order.
            String[] modes = {"正常", "通透", "抗风噪", "主动降噪"};
            for (int mask = 1; mask < 16; mask++) {
                if (Integer.bitCount(mask) < 2) continue;
                String[] names = {"", "", "", "", ""};
                for (int i = 0; i < modes.length; i++) {
                    if ((mask & (1 << i)) == 0) continue;
                    String[] labels = words.get(modes[i]);
                    for (int j = 0; j < names.length; j++) {
                        if (!names[j].isEmpty()) names[j] += j == 2 || j == 4 ? ", " : "、";
                        names[j] += j == 0 ? modes[i] : labels[j - 1];
                    }
                }
                add(names[0], names[1], names[2], names[3], names[4]);
            }
            rule("耳机未接受「音频协议 ", "(.+)」（ACK ([A-Fa-f0-9 ]+)）", "耳機未接受音訊編碼 $1（ACK $2）", "Codec $1 rejected (ACK $2)", "コーデック $1 を拒否（ACK $2）", "코덱 $1 거부됨 (ACK $2)");
            rule("耳机未接受「", "(.+)」（ACK ([A-Fa-f0-9 ]+)）", "耳機未接受「$1」（ACK $2）", "Earbuds rejected “$1” (ACK $2)", "「$1」を拒否（ACK $2）", "이어폰에서 ‘$1’ 거부됨 (ACK $2)");
        }

        static void mediaTemplates() {
            String category = "(水声|林野|静室|本地)";
            String clock = "((?:[0-9]+:)?[0-9]{2}:[0-9]{2})";
            rule("", category + "   /   ([0-9]+ · [0-9]+)", "@1   /   $2", "@1   /   $2", "@1   /   $2", "@1   /   $2");
            rule("", category + "  " + clock, "@1  $2", "@1  $2", "@1  $2", "@1  $2");
            rule("当前 · ", category + "  " + clock, "目前 · @1  $2", "Current · @1  $2", "選択中 · @1  $2", "현재 · @1  $2");
            rule("混音 +", "([0-9]+)", "混音 +$1", "Mix +$1", "ミックス +$1", "믹스 +$1");
            rule("正在混音 · ", "([0-9]+) 路", "正在混音 · $1 路", "Mixing · $1 tracks", "ミックス中 · $1 音源", "믹스 중 · $1개");
            rule("", "([0-9]+) 分钟", "$1 分鐘", "$1 min", "$1 分", "$1분");
            rule("删除「", "(.+)」？", "刪除「$1」？", "Delete “$1”?", "「$1」を削除しますか？", "‘$1’을 삭제할까요?");
            rule("设备文件 · ", "([0-9]+) 条", "裝置檔案 · $1 筆", "Device files · $1", "デバイスのファイル · $1 件", "기기 파일 · $1개");
            rule("设备文件操作响应码 ", "([0-9]+)", "裝置檔案操作回應碼 $1", "File operation response: $1", "ファイル操作の応答：$1", "파일 작업 응답 코드 $1");
            add("存储信息不完整，请重新连接设备后重试。", "儲存資訊不完整，請重新連線後重試。", "Incomplete storage info. Reconnect and retry.", "容量情報が不完全です。再接続して再試行してください。", "저장 정보가 불완전합니다. 다시 연결한 후 시도하세요.");
            add("录音列表不完整，请重新连接设备后重试。", "錄音清單不完整，請重新連線後重試。", "Incomplete recording list. Reconnect and retry.", "録音一覧が不完全です。再接続して再試行してください。", "녹음 목록이 불완전합니다. 다시 연결한 후 시도하세요.");
            rule("已接收 ", "([0-9]+(?:\\.[0-9]+)? (?:B|KB|MB))", "已接收 $1", "Received $1", "$1 受信済み", "$1 수신됨");
            rule("", "(手机|设备|导入) · (.+)", "@1 · $2", "@1 · $2", "@1 · $2", "@1 · $2");
            rule("", "(.+)\n仅接收设备推送的录音，暂不支持主动拉取。", "$1\n僅接收裝置主動傳送的錄音，暫不支援主動擷取。", "$1\nOnly recordings sent by the device can be received. Manual retrieval is unavailable.", "$1\nデバイスから送られた録音のみ受信できます。手動取得はできません。", "$1\n기기에서 보낸 녹음만 받을 수 있습니다. 직접 가져오기는 지원하지 않습니다.");
            rule("左耳 ", "([0-9]+/[0-9]+) 分钟    右耳 ([0-9]+/[0-9]+) 分钟\n(空闲|音视频录音|现场录音|通话录音) · (左耳|右耳)", "左耳 $1 分鐘    右耳 $2 分鐘\n@3 · @4", "L $1 min    R $2 min\n@3 · @4", "左 $1 分    右 $2 分\n@3 · @4", "왼쪽 $1분    오른쪽 $2분\n@3 · @4");
            String date = "[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}";
            rule("", "(.+) · " + clock + "\n(左耳|右耳) · 类型 ([0-9]+)( · " + date + ")?", "$1 · $2\n@3 · 類型 $4$5", "$1 · $2\n@3 · Type $4$5", "$1 · $2\n@3 · 種別 $4$5", "$1 · $2\n@3 · 유형 $4$5");
            rule("", "(.+\n" + date + ")\n仅删除本应用内的副本，删除后无法恢复。", "$1\n僅刪除此應用程式內的副本，刪除後無法復原。", "$1\nOnly the app copy will be deleted. This cannot be undone.", "$1\nアプリ内のコピーのみ削除します。元に戻せません。", "$1\n앱 내 사본만 삭제합니다. 복구할 수 없습니다.");
        }

        static void versionTemplates() {
            rule("当前版本  ", "(.+)", "目前版本  $1", "Version  $1", "バージョン  $1", "현재 버전  $1");
            String version = "(未检测到官方应用|官方应用有新版本|已安装的官方应用版本较高|官方应用已是最新版本)";
            String release = "\n官方发布版本  (.+)(\n\n[\\s\\S]*)?";
            rule("", version + release, "@1\n官方發布版本  $2$3", "@1\nOfficial release  $2$3", "@1\n公式版  $2$3", "@1\n공식 배포 버전  $2$3");
            rule("", version + "\n已安装版本  (.+)" + release, "@1\n已安裝版本  $2\n官方發布版本  $3$4", "@1\nInstalled  $2\nOfficial release  $3$4", "@1\nインストール済み  $2\n公式版  $3$4", "@1\n설치 버전  $2\n공식 배포 버전  $3$4");
            rule("请检查浏览器是否可用，或在浏览器访问\n", "(https://\\S+)", "請確認瀏覽器可用，或前往\n$1", "Check your browser or visit\n$1", "ブラウザを確認するか次の URL を開いてください\n$1", "브라우저를 확인하거나 다음 주소를 여세요\n$1");
            add("\n同名设备有多个硬件版本。当前仅按名称查询，请在官方应用中确认型号。", "\n同名裝置有不同硬體版本。僅依名稱查詢，請在官方應用程式確認型號。", "\nSeveral models share this name. Confirm the hardware in the official app.", "\n同名の機種があります。名前のみで検索するため、公式アプリで機種を確認してください。", "\n이름이 같은 모델이 있습니다. 이름으로만 조회하므로 공식 앱에서 모델을 확인하세요.");
            add("\n检查时仅发送型号、客户端构建号和语言等公开参数。", "\n檢查時僅傳送型號、用戶端組建編號與語言等公開參數。", "\nChecks send only public details such as model, app build and language.", "\n機種、アプリのビルド番号、言語などの公開情報のみ送信します。", "\n모델, 앱 빌드 번호, 언어 등 공개 정보만 전송합니다.");
            String model = "([a-zA-Z0-9_-]+)(\n同名设备有多个硬件版本。当前仅按名称查询，请在官方应用中确认型号。)?";
            rule("查询型号  ", model + "(\n检查时仅发送型号、客户端构建号和语言等公开参数。)?", "查詢型號  $1@2@3", "Model  $1@2@3", "機種  $1@2@3", "조회 모델  $1@2@3");
            add("\n暂无可校验的下载包。", "\n暫無可驗證的下載套件。", "\nNo verifiable download available.", "\n検証可能なパッケージはありません。", "\n검증 가능한 다운로드가 없습니다.");
            String heading = model + "\n发布版本  ([0-9]+) · (当前版本无法比较|与当前版本一致|当前版本较高|发现新版本)\n\n更新说明\n";
            String unavailable = "(\n暂无可校验的下载包。)?";
            // The notes are opaque vendor text. Only localize the fallback and app-generated footer.
            for (String notes : new String[]{"(厂商未提供更新说明)", "([\\s\\S]+?)"}) {
                String body = heading + notes;
                String field = notes.startsWith("(厂商") ? "@5" : "$5";
                String tw = "查詢型號  $1@2\n發布版本  $3 · @4\n\n更新說明\n" + field;
                String en = "Model  $1@2\nRelease  $3 · @4\n\nRelease notes\n" + field;
                String ja = "機種  $1@2\n公開版  $3 · @4\n\n更新内容\n" + field;
                String ko = "조회 모델  $1@2\n배포 버전  $3 · @4\n\n업데이트 내용\n" + field;
                rule("查询型号  ", body + "\n升级需要官方应用构建号 ([0-9]+) 或更高版本。" + unavailable,
                        tw + "\n更新需要官方應用程式組建編號 $6 或以上。@7", en + "\nRequires official app build $6 or later.@7",
                        ja + "\n公式アプリのビルド $6 以上が必要です。@7", ko + "\n공식 앱 빌드 $6 이상이 필요합니다.@7");
                rule("查询型号  ", body + unavailable, tw + "@6", en + "@6", ja + "@6", ko + "@6");
            }
            rule("文件格式和传输校验通过，未验证厂商签名。\n镜像大小  ", "([0-9]+) 字节\nSHA-256\n([A-Fa-f0-9]+)", "格式與傳輸驗證通過，未驗證廠商簽章。\n映像大小  $1 位元組\nSHA-256\n$2", "Format and transfer verified. Vendor signature unverified.\nImage size  $1 bytes\nSHA-256\n$2", "形式と転送を検証済み。配布元の署名は未検証です。\nサイズ  $1 バイト\nSHA-256\n$2", "형식 및 전송 검증 완료. 제조사 서명은 확인되지 않았습니다.\n크기  $1바이트\nSHA-256\n$2");
        }
    }
}
