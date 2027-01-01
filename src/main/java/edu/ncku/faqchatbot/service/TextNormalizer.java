package edu.ncku.faqchatbot.service;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class TextNormalizer {

    private static final Map<String, String> PHRASES = buildPhrases();
    private static final Map<Character, Character> CHARACTERS = buildCharacters();

    private TextNormalizer() {
    }

    public static String normalize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String nfkc = Normalizer.normalize(text, Normalizer.Form.NFKC);
        String replaced = applyPhrases(nfkc);
        StringBuilder out = new StringBuilder(replaced.length());
        for (int i = 0; i < replaced.length(); i++) {
            char ch = replaced.charAt(i);
            if (Character.getType(ch) == Character.FORMAT) {
                continue;
            }
            out.append(CHARACTERS.getOrDefault(ch, ch));
        }
        return out.toString();
    }

    public static String compact(String text) {
        String normalized = normalize(text);
        StringBuilder out = new StringBuilder(normalized.length());
        for (int i = 0; i < normalized.length(); i++) {
            char ch = normalized.charAt(i);
            if (Character.isLetterOrDigit(ch)) {
                out.append(Character.toLowerCase(ch));
            }
        }
        return out.toString();
    }

    private static String applyPhrases(String text) {
        String result = text;
        for (Map.Entry<String, String> entry : PHRASES.entrySet()) {
            if (result.contains(entry.getKey())) {
                result = result.replace(entry.getKey(), entry.getValue());
            }
        }
        return result;
    }

    private static Map<String, String> buildPhrases() {
        List<String[]> pairs = new ArrayList<>(List.of(
                new String[]{"复杂", "複雜"},
                new String[]{"复制", "複製"},
                new String[]{"复印", "複印"},
                new String[]{"重复", "重複"},
                new String[]{"复数", "複數"},
                new String[]{"复查", "複查"},
                new String[]{"复选", "複選"},
                new String[]{"复合", "複合"},
                new String[]{"头发", "頭髮"},
                new String[]{"理发", "理髮"},
                new String[]{"发型", "髮型"},
                new String[]{"白发", "白髮"},
                new String[]{"假发", "假髮"},
                new String[]{"计划书", "計畫書"},
                new String[]{"计划", "計畫"},
                new String[]{"规划", "規劃"},
                new String[]{"策划", "策劃"},
                new String[]{"轻松", "輕鬆"},
                new String[]{"放松", "放鬆"},
                new String[]{"宽松", "寬鬆"},
                new String[]{"松绑", "鬆綁"},
                new String[]{"日历", "日曆"},
                new String[]{"月历", "月曆"},
                new String[]{"年历", "年曆"},
                new String[]{"农历", "農曆"},
                new String[]{"阳历", "陽曆"},
                new String[]{"阴历", "陰曆"},
                new String[]{"西历", "西曆"},
                new String[]{"历法", "曆法"},
                new String[]{"准备", "準備"},
                new String[]{"标准", "標準"},
                new String[]{"准确", "準確"},
                new String[]{"准时", "準時"},
                new String[]{"准则", "準則"},
                new String[]{"水准", "水準"},
                new String[]{"哪里", "哪裡"},
                new String[]{"这里", "這裡"},
                new String[]{"那里", "那裡"},
                new String[]{"里面", "裡面"},
                new String[]{"心里", "心裡"},
                new String[]{"家里", "家裡"},
                new String[]{"手里", "手裡"},
                new String[]{"关系", "關係"},
                new String[]{"联系", "聯繫"},
                new String[]{"尽量", "儘量"},
                new String[]{"尽快", "儘快"},
                new String[]{"收获", "收穫"},
                new String[]{"奋斗", "奮鬥"},
                new String[]{"斗争", "鬥爭"},
                new String[]{"战斗", "戰鬥"},
                new String[]{"冲洗", "沖洗"},
                new String[]{"冲泡", "沖泡"},
                new String[]{"冲水", "沖水"},
                new String[]{"冲澡", "沖澡"},
                new String[]{"干燥", "乾燥"},
                new String[]{"干净", "乾淨"},
                new String[]{"饼干", "餅乾"},
                new String[]{"干部", "幹部"},
                new String[]{"干活", "幹活"},
                new String[]{"能干", "能幹"},
                new String[]{"制造", "製造"},
                new String[]{"制作", "製作"},
                new String[]{"制品", "製品"},
                new String[]{"定制", "定製"},
                new String[]{"绘制", "繪製"},
                new String[]{"关于", "關於"},
                new String[]{"对于", "對於"},
                new String[]{"由于", "由於"},
                new String[]{"至于", "至於"},
                new String[]{"等于", "等於"},
                new String[]{"属于", "屬於"},
                new String[]{"位于", "位於"},
                new String[]{"便于", "便於"},
                new String[]{"终于", "終於"},
                new String[]{"一只", "一隻"},
                new String[]{"两只", "兩隻"},
                new String[]{"三只", "三隻"}
        ));
        pairs.sort(Comparator.comparingInt((String[] pair) -> pair[0].length()).reversed());
        Map<String, String> phrases = new java.util.LinkedHashMap<>();
        for (String[] pair : pairs) {
            phrases.put(pair[0], pair[1]);
        }
        return phrases;
    }

    private static Map<Character, Character> buildCharacters() {
        String data = """
                爱愛 碍礙 袄襖 罢罷 摆擺 败敗 办辦 帮幫 宝寶 报報 币幣 毕畢 边邊 变變 标標 鳖鱉 别別 宾賓 饼餅 补補 财財 参參 蚕蠶 灿燦 仓倉 层層 搀攙 产產 长長 偿償 厂廠 车車 彻徹 尘塵 陈陳 称稱 惩懲 迟遲 冲衝 虫蟲 筹籌 绸綢 处處 触觸 传傳 疮瘡 闯闖 创創 锤錘 纯純 词詞 辞辭 聪聰 丛叢
                担擔 单單 胆膽 弹彈 当當 挡擋 党黨 荡蕩 档檔 导導 岛島 灯燈 邓鄧 敌敵 递遞 点點 电電 淀澱 钓釣 调調 谍諜 叠疊 钉釘 顶頂 订訂 东東 动動 冻凍 独獨 读讀 断斷 缎緞 队隊 对對 吨噸 夺奪 堕墮 儿兒 尔爾 饵餌 贰貳
                发發 罚罰 阀閥 矾礬 烦煩 贩販 访訪 纺紡 飞飛 废廢 费費 纷紛 坟墳 奋奮 愤憤 粪糞 丰豐 风風 枫楓 疯瘋 锋鋒 冯馮 缝縫 讽諷 凤鳳 肤膚 妇婦 复復
                该該 盖蓋 冈岡 刚剛 纲綱 钢鋼 岗崗 阁閣 个個 给給 巩鞏 贡貢 构構 购購 够夠 顾顧 关關 观觀 馆館 惯慣 贯貫 广廣 规規 柜櫃 国國 过過
                汉漢 号號 轰轟 红紅 后後 壶壺 护護 沪滬 户戶 话話 华華 画畫 怀懷 坏壞 欢歡 环環 还還 换換 唤喚 痪瘓 黄黃 谎謊 挥揮 辉輝 毁毀 贿賄 秽穢 会會 汇匯 讳諱 诲誨 绘繪 荤葷 浑渾 获獲 祸禍
                击擊 机機 积積 饥饑 讥譏 鸡雞 绩績 缉緝 极極 级級 挤擠 几幾 剂劑 济濟 计計 记記 际際 继繼 纪紀 夹夾 荚莢 颊頰 贾賈 钾鉀 价價 驾駕 歼殲 监監 坚堅 笺箋 间間 艰艱 缄緘 茧繭 检檢 减減 碱鹼 拣揀 捡撿 简簡 俭儉 荐薦 槛檻 鉴鑑 践踐 贱賤 见見 键鍵 舰艦 剑劍 饯餞 渐漸 溅濺 涧澗 将將 浆漿 奖獎 讲講 酱醬 胶膠 浇澆 骄驕 娇嬌 搅攪 铰鉸 矫矯 觉覺 较較 轿轎 阶階 节節 洁潔 结結 诫誡 届屆 紧緊 锦錦 仅僅 谨謹 进進 晋晉 烬燼 尽盡 劲勁 荆荊 茎莖 鲸鯨 惊驚 经經 颈頸 静靜 镜鏡 竞競 净淨 纠糾 旧舊 驹駒 举舉 据據 剧劇 惧懼 锯鋸 决決 绝絕 钧鈞 军軍 骏駿
                开開 凯凱 壳殼 课課 垦墾 恳懇 夸誇 块塊 亏虧 扩擴 阔闊
                蜡蠟 腊臘 来來 莱萊 赖賴 兰蘭 拦攔 栏欄 烂爛 滥濫 捞撈 劳勞 涝澇 乐樂 垒壘 类類 泪淚 离離 礼禮 丽麗 厉厲 励勵 历歷 联聯 连連 莲蓮 怜憐 炼煉 练練 粮糧 两兩 辆輛 疗療 辽遼 猎獵 临臨 邻鄰 灵靈 龄齡 铃鈴 岭嶺 领領 刘劉 浏瀏 龙龍 聋聾 笼籠 垄壟 拢攏 陇隴 楼樓 芦蘆 卢盧 炉爐 陆陸 驴驢 虑慮 滤濾 绿綠 乱亂 仑侖 罗羅 萝蘿 逻邏 锣鑼 骡騾 络絡
                妈媽 马馬 玛瑪 码碼 蚂螞 骂罵 吗嗎 买買 卖賣 迈邁 麦麥 脉脈 瞒瞞 馒饅 蛮蠻 满滿 猫貓 贸貿 么麼 没沒 门門 闷悶 们們 梦夢 谜謎 弥彌 觅覓 绵綿 缅緬 庙廟 灭滅 悯憫 闽閩 鸣鳴 铭銘 谬謬 谋謀 亩畝
                纳納 难難 脑腦 恼惱 闹鬧 馁餒 内內 拟擬 腻膩 酿釀 鸟鳥 聂聶 镍鎳 宁寧 拧擰 泞濘 钮鈕 纽紐 农農 浓濃 疟瘧 欧歐 鸥鷗 呕嘔
                盘盤 庞龐 赔賠 喷噴 鹏鵬 骗騙 飘飄 贫貧 频頻 苹蘋 凭憑 评評 扑撲 铺鋪 谱譜
                栖棲 齐齊 骑騎 岂豈 启啟 气氣 弃棄 牵牽 迁遷 佥僉 签簽 谦謙 钱錢 钳鉗 潜潛 浅淺 谴譴 枪槍 呛嗆 墙牆 蔷薔 强強 抢搶 桥橋 侨僑 翘翹 窍竅 窃竊 亲親 轻輕 氢氫 倾傾 顷頃 请請 庆慶 琼瓊 穷窮 趋趨 区區 驱驅 躯軀 权權 劝勸 却卻 鹊鵲
                让讓 饶饒 扰擾 绕繞 热熱 认認 纫紉 荣榮 绒絨 软軟 锐銳 闰閏 润潤
                洒灑 萨薩 鳃鰓 赛賽 伞傘 丧喪 骚騷 扫掃 涩澀 杀殺 纱紗 筛篩 晒曬 伤傷 赏賞 烧燒 绍紹 赊賒 摄攝 慑懾 设設 绅紳 审審 婶嬸 肾腎 渗滲 声聲 绳繩 胜勝 圣聖 师師 狮獅 湿濕 诗詩 时時 蚀蝕 实實 识識 驶駛 势勢 适適 释釋 饰飾 视視 试試 寿壽 兽獸 枢樞 输輸 属屬 术術 树樹 竖豎 帅帥 双雙 谁誰 税稅 顺順 说說 硕碩 烁爍 丝絲 饲飼 颂頌 讼訟 诵誦 苏蘇 诉訴 肃肅 虽雖 随隨 绥綏 岁歲 孙孫 损損 缩縮 琐瑣 锁鎖
                态態 摊攤 贪貪 谈談 坛壇 叹嘆 汤湯 烫燙 涛濤 绦絛 腾騰 誊謄 体體 条條 贴貼 铁鐵 厅廳 听聽 铜銅 统統 头頭 图圖 团團 颓頹 蜕蛻 脱脫 驼駝 鸵鴕 椭橢
                洼窪 袜襪 弯彎 湾灣 顽頑 万萬 网網 韦韋 违違 围圍 为為 维維 伟偉 伪偽 纬緯 谓謂 卫衛 温溫 闻聞 纹紋 稳穩 问問 挝撾 蜗蝸 涡渦 窝窩 卧臥 呜嗚 钨鎢 乌烏 诬誣 无無 芜蕪 吴吳 坞塢 雾霧 务務 误誤 恶惡
                牺犧 袭襲 习習 铣銑 戏戲 细細 虾蝦 辖轄 峡峽 侠俠 狭狹 厦廈 吓嚇 鲜鮮 纤纖 贤賢 衔銜 显顯 险險 现現 献獻 县縣 馅餡 羡羨 宪憲 线線 厢廂 镶鑲 乡鄉 详詳 响響 项項 萧蕭 销銷 晓曉 啸嘯 蝎蠍 协協 挟挾 携攜 胁脅 谐諧 写寫 泻瀉 谢謝 锌鋅 衅釁 兴興 汹洶 锈鏽 绣繡 虚虛 嘘噓 须須 许許 绪緒 续續 轩軒 悬懸 选選 癣癬 绚絢 学學 勋勳 询詢 寻尋 训訓 讯訊 逊遜
                压壓 鸦鴉 鸭鴨 哑啞 亚亞 讶訝 烟煙 盐鹽 严嚴 颜顏 阎閻 艳艷 厌厭 砚硯 彦彥 谚諺 验驗 鸯鴦 杨楊 扬揚 疡瘍 阳陽 痒癢 养養 样樣 瑶瑤 摇搖 尧堯 遥遙 药藥 钥鑰 爷爺 页頁 业業 叶葉 医醫 铱銥 颐頤 遗遺 仪儀 蚁蟻 艺藝 亿億 忆憶 义義 议議 谊誼 译譯 异異 绎繹 荫蔭 阴陰 银銀 饮飲 隐隱 樱櫻 婴嬰 鹰鷹 应應 缨纓 莹瑩 萤螢 营營 荧熒 蝇蠅 赢贏 颖穎 哟喲 拥擁 佣傭 踊踴 咏詠 涌湧 优優 忧憂 邮郵 铀鈾 犹猶 诱誘 与與 屿嶼 语語 誉譽 渊淵 园園 员員 圆圓 缘緣 远遠 愿願 约約 跃躍 云雲 郧鄖 匀勻 陨隕 运運 蕴蘊 韵韻
                杂雜 灾災 赞讚 暂暫 赃贓 凿鑿 枣棗 责責 择擇 则則 泽澤 贼賊 赠贈 轧軋 铡鍘 闸閘 诈詐 斋齋 债債 毡氈 盏盞 斩斬 辗輾 崭嶄 栈棧 战戰 绽綻 张張 涨漲 帐帳 账賬 胀脹 赵趙 蛰蟄 辙轍 锗鍺 这這 侦偵 针針 诊診 阵陣 挣掙 睁睜 争爭 郑鄭 证證 织織 职職 执執 纸紙 挚摯 掷擲 帜幟 质質 滞滯 钟鐘 终終 种種 肿腫 众眾 诌謅 轴軸 皱皺 昼晝 骤驟 猪豬 诸諸 诛誅 烛燭 嘱囑 贮貯 铸鑄 筑築 驻駐 专專 砖磚 转轉 赚賺 桩樁 庄莊 装裝 妆妝 壮壯 状狀 锥錐 坠墜 缀綴 谆諄 资資 渍漬 踪蹤 综綜 总總 纵縱 邹鄒 组組 钻鑽 咨諮 挂掛
                书書 从從 伦倫 侣侶 侧側 储儲 况況 凉涼 乔喬 宽寬 带帶 库庫 归歸 错錯 恋戀 数數
                """;
        Map<Character, Character> characters = new HashMap<>();
        for (String token : data.trim().split("\\s+")) {
            if (token.length() != 2) {
                throw new IllegalStateException("Invalid simplified/traditional mapping token: " + token);
            }
            characters.put(token.charAt(0), token.charAt(1));
        }
        return Map.copyOf(characters);
    }
}
