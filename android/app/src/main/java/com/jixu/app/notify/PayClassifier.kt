package com.jixu.app.notify

import com.jixu.app.core.getCategoryName
import com.jixu.app.core.getSubcategoryName

/**
 * 自动记账 · 商户名 → 分类。
 *
 * 只用三端共有的默认分类 key（`core/Categories.kt`），不新造分类 ——
 * 否则账单同步到小程序/桌面端会显示成一串英文 key。
 * 规则是「包含即命中、先到先得」，所以具体的品类要排在泛词前面。
 */
data class PayCategory(val categoryKey: String, val subcategoryKey: String) {
    val categoryName: String get() = getCategoryName(categoryKey)
    val subcategoryName: String get() = getSubcategoryName(categoryKey, subcategoryKey)

    /** 卡片上显示成「购物消费 · 日用百货」 */
    val label: String get() = "$categoryName · $subcategoryName"
}

object PayClassifier {

    private class Rule(val keywords: List<String>, val categoryKey: String, val subcategoryKey: String) {
        val cat: PayCategory get() = PayCategory(categoryKey, subcategoryKey)
    }

    /** 落到「餐饮饮食」但看不出具体时段的：按付款时刻猜早/午/晚。 */
    private val MEAL_WORDS = listOf(
        "餐厅", "餐馆", "饭店", "酒楼", "火锅", "烧烤", "烤肉", "小吃", "快餐", "汉堡", "披萨", "饺子",
        "米线", "米粉", "麻辣烫", "拉面", "牛肉面", "料理", "寿司", "盖浇", "煲仔", "食堂", "美食", "正餐",
        "麦当劳", "肯德基", "必胜客", "海底捞", "西贝",
    )

    private val RULES = listOf(
        // —— 购物消费的细分（先于泛购物词，避免「京东数码」被当成综合购物）
        Rule(listOf("数码", "手机", "电脑", "耳机", "相机", "苹果", "apple", "小米之家", "华为", "苏宁"), "shopping", "digital"),
        Rule(listOf("服装", "鞋", "优衣库", "zara", "耐克", "阿迪", "李宁", "内衣", "袜"), "shopping", "clothing"),
        Rule(listOf("美妆", "屈臣氏", "丝芙兰", "化妆", "护肤", "面膜"), "shopping", "beauty"),
        Rule(listOf("奢侈", "lv", "gucci"), "shopping", "luxury"),

        // —— 餐饮：先细分，再按时段兜底
        Rule(
            listOf(
                "咖啡", "奶茶", "茶饮", "果汁", "饮品", "甜品", "蛋糕", "面包", "雪糕", "冰淇淋", "零食",
                "星巴克", "瑞幸", "喜茶", "奈雪", "蜜雪", "茶百道", "古茗", "霸王茶姬", "可乐",
            ),
            "food", "snack",
        ),
        Rule(listOf("早餐", "包子", "油条", "豆浆", "煎饼", "粥铺"), "food", "breakfast"),

        // —— 超市生鲜（比日用百货更具体，先命中）
        Rule(
            listOf(
                "超市", "生鲜", "菜市场", "菜场", "买菜", "华润", "永辉", "盒马", "大润发", "沃尔玛",
                "家乐福", "银座", "家家悦", "物美", "联华", "钱大妈", "蔬菜", "水果",
            ),
            "shopping", "supermarket",
        ),
        // —— 综合购物 / 便利店
        Rule(
            listOf(
                "百货", "商场", "购物中心", "广场", "全家", "罗森", "美宜佳", "便利", "7-11", "711",
                "淘宝", "天猫", "京东", "拼多多", "闲鱼", "唯品会",
            ),
            "shopping", "daily",
        ),
        Rule(listOf("外卖", "美团", "饿了么"), "food", "takeout"),
        Rule(listOf("聚餐", "请客"), "food", "party"),

        // —— 交通出行
        Rule(listOf("加油", "中石化", "中石油", "壳牌", "加气", "充电桩", "充电站", "换电"), "transport", "fuel"),
        Rule(listOf("滴滴", "出行", "打车", "曹操", "t3", "首汽", "花小猪", "高德"), "transport", "taxi"),
        Rule(listOf("地铁", "公交", "一卡通", "交通卡", "轨道交通"), "transport", "bus"),
        Rule(listOf("停车"), "transport", "parking"),
        Rule(listOf("铁路", "12306", "高铁", "火车"), "transport", "train"),
        Rule(listOf("航空", "机票", "机场"), "transport", "flight"),

        // —— 医疗健康
        Rule(listOf("药店", "大药房", "医药", "药品"), "medical", "medicine"),
        Rule(listOf("医院", "门诊", "诊所", "口腔", "卫生院", "眼科", "牙科"), "medical", "doctor"),
        Rule(listOf("体检", "保健"), "medical", "checkup"),

        // —— 娱乐休闲
        Rule(listOf("电影", "影城", "影院", "演出", "门票", "景区", "剧本杀", "密室"), "entertainment", "movie"),
        Rule(listOf("健身", "游泳", "球馆", "瑜伽", "运动"), "entertainment", "fitness"),
        Rule(listOf("游戏", "steam", "点券"), "entertainment", "game"),
        Rule(listOf("ktv", "酒吧", "夜店", "livehouse"), "entertainment", "bar"),
        Rule(listOf("旅行", "旅游", "酒店", "民宿", "携程"), "entertainment", "travel"),

        // —— 教育学习
        Rule(listOf("文具", "晨光", "得力"), "education", "stationery"),
        Rule(listOf("书店", "图书", "当当", "书城"), "education", "book"),
        Rule(listOf("课程", "培训", "网课", "教育", "学费"), "education", "course"),
        Rule(listOf("考试", "报名"), "education", "exam"),

        // —— 住房居家
        Rule(listOf("房租", "租房", "公寓"), "housing", "rent"),
        Rule(listOf("物业"), "housing", "property"),
        Rule(listOf("水费", "电费", "燃气", "宽带", "供暖", "水电", "自来水"), "housing", "utility"),
        Rule(listOf("家具", "家电", "宜家"), "housing", "furniture"),

        // —— 人情往来 / 金融 / 宠物 / 其他
        Rule(listOf("红包"), "social", "gift"),
        Rule(listOf("保险"), "finance", "insurance"),
        Rule(listOf("基金", "理财", "证券"), "finance", "invest"),
        Rule(listOf("还款", "信用卡", "花呗", "白条"), "finance", "loan"),
        Rule(listOf("宠物医院", "宠物诊所"), "pet", "pet_medical"),
        Rule(listOf("宠物", "猫粮", "狗粮"), "pet", "pet_other"),
        Rule(listOf("快递", "顺丰", "菜鸟", "中通", "圆通", "韵达", "邮政"), "other", "express"),
    )

    /**
     * @param merchant  解析出来的商户名（可能是空串）
     * @param hour      付款时刻（0-23），只用来给「餐饮」猜早/午/晚
     * @param userRules 用户在设置页里自己加的规则，优先级最高
     */
    fun classify(
        merchant: String,
        hour: Int,
        userRules: List<PayRules.Rule> = emptyList(),
    ): PayCategory {
        // 用户自己定的规则先说话
        PayRules.match(userRules, merchant)?.let { return it }
        val m = merchant.lowercase()
        if (m.isNotEmpty()) {
            if (MEAL_WORDS.any { m.contains(it) }) {
                return PayCategory("food", mealSub(hour))
            }
            for (r in RULES) {
                if (r.keywords.any { m.contains(it) }) return r.cat
            }
        }
        return PayCategory("other", "misc")
    }

    /** 看不出吃的是哪顿，就按付款时间猜。 */
    fun mealSub(hour: Int): String = when {
        hour < 10 -> "breakfast"
        hour < 15 -> "lunch"
        else -> "dinner"
    }
}
