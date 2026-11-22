package com.jixu.app.ui.cloud

import com.jixu.app.ui.screens.cloud.miniCodeErrorText
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 云同步弹窗：小程序码失败原因的文案翻译（把云开发的英文错误换成人话，并给 6 位码兜底） */
class MiniCodeErrorTextTest {

    private val accessTokenErr =
        "errCode: -501001 resource system error | errMsg: wxacode.getUnlimited:fail invalid wx openapi access_token " +
            "更多错误信息请访问：https://docs.cloudbase.net/error-code/basic/INVALID_WX_ACCESS_TOKEN"

    @Test
    fun `access_token 失效说成云开发授权问题并引导 6 位码`() {
        val text = miniCodeErrorText(accessTokenErr)
        assertTrue(text.contains("access_token 失效"))
        assertTrue(text.contains("6 位配对码"))
        assertFalse("不该把原始英文错误和文档链接甩给用户", text.contains("docs.cloudbase.net"))
        assertFalse(text.contains("errCode"))
    }

    @Test
    fun `权限类错误提示检查 config 与重新部署`() {
        val text = miniCodeErrorText("errCode: -501001 | errMsg: function has no permission EXCEED_AUTHORITY")
        assertTrue(text.contains("config.json"))
        assertTrue(text.contains("重新部署"))
    }

    @Test
    fun `令牌格式错误提示重新生成`() {
        assertTrue(miniCodeErrorText("BAD_TOKEN").contains("重新点一次生成"))
    }

    @Test
    fun `空错误也有兜底文案`() {
        val text = miniCodeErrorText("   ")
        assertTrue(text.contains("6 位配对码"))
    }

    @Test
    fun `未知错误保留摘要但去掉文档链接尾巴`() {
        val text = miniCodeErrorText("some weird failure 更多错误信息请访问：https://example.com/x")
        assertTrue(text.contains("some weird failure"))
        assertFalse(text.contains("example.com"))
        assertTrue(text.contains("6 位配对码"))
    }
}
