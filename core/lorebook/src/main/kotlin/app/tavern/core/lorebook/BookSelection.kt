package app.tavern.core.lorebook

import app.tavern.core.model.BookOverride

/**
 * 一层书配置（会话 / 卡）的合成视图：先看会话，再退回卡，最后交给调用方给的"文件/全局"默认值。
 *
 * 为什么单独一个类：世界书的生效顺序有**两级粒度**（书级 + 条目级），两级各走一条链，
 * 写在 `scanWorldInfo` 里很容易漏掉某一级。这里只有几个纯函数，单测钉住。
 */
public class BookLayers(
    public val session: BookOverride? = null,
    public val card: BookOverride? = null,
) {
    /** 书级：`null` = 这一层没意见。 */
    public fun enabledOrNull(): Boolean? = session?.enabled ?: card?.enabled

    /** 书级生效值；两层都没意见就用 [fallback]（全局书 = 书自身开关，内嵌书 = true）。 */
    public fun enabled(fallback: Boolean): Boolean = enabledOrNull() ?: fallback

    /** 条目级：`null` = 两层都没意见，交给文件里的 `disable` / `enabled`。 */
    public fun entryOrNull(uid: Int): Boolean? =
        session?.entries?.get(uid) ?: card?.entries?.get(uid)

    /** 条目级生效值。 */
    public fun entry(uid: Int, fallback: Boolean): Boolean = entryOrNull(uid) ?: fallback
}

/**
 * 全局书的书级开关：**显式覆盖 > 选择集合 > 书自身开关**。
 *
 * [onlyBookNames] 是旧的"参与哪几本书"（null = 跟随；空集 = 明确全不要），
 * 它和新的 `BookOverride.enabled` 是两种表达，同时存在时以显式覆盖为准。
 */
public fun globalBookEnabled(
    name: String,
    layers: BookLayers,
    onlyBookNames: Set<String>?,
    fallback: Boolean,
): Boolean = layers.enabledOrNull() ?: onlyBookNames?.contains(name) ?: fallback
