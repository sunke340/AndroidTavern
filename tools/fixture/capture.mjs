#!/usr/bin/env node
// 从原版 SillyTavern 录一份 golden fixture：把真实生成流程发出的请求体抓下来。
//
// 用法（先确保 ST 已在本机 8000 端口跑着）：
//   node tools/fixture/capture.mjs --out fixtures/expected/P0-5-prompt-basic.json
//
// 原理：用 Playwright 打开原版页面，把 window.fetch 换成拦截器，然后调用原版的
// Generate('normal')。请求体是原版自己组装的——我们一个字段都不碰，只抄。
// 这样得到的不是"我们认为原版会发什么"，而是"原版实际发了什么"。

import fs from 'node:fs';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

const ROOT = path.resolve(new URL('../..', import.meta.url).pathname);
const ST_BASE = process.env.ST_BASE_URL || 'http://127.0.0.1:8000';

function arg(name, fallback = null) {
    const i = process.argv.indexOf(`--${name}`);
    return i > -1 && process.argv[i + 1] ? process.argv[i + 1] : fallback;
}

const OUT = arg('out', 'fixtures/expected/capture.json');
const CHARACTER = arg('character', 'Seraphina');
const SEED = arg('seed', null);
// --dump-chat：把原版**当前聊天数组**原样存一份（证明"新建聊天后第一条到底是什么"）。
// 只存内存里的 chat，不读磁盘——避免和别的录制互相干扰。
const DUMP_CHAT = arg('dump-chat', null);
// --wi-settings：世界书的全局开关（recursive / budget / depth / group scoring …），传 JSON。
// 用原版自己的 updateWorldInfoSettings() 设进去，不去点 DOM 复选框——那套选择器太脆。
const WI_SETTINGS = arg('wi-settings', null) ? JSON.parse(arg('wi-settings')) : null;
// --import-embedded-world：把卡内嵌世界书真的导入成原版的世界书文件并挂到这张卡上。
// 不做这一步，原版只在界面上弹一个"要不要导入？"的对话框，然后**什么都不注入**——
// 我第一次录 P1-2 就录出一份没有世界书的请求体（chat 里连条目都没有）。
const IMPORT_EMBEDDED = process.argv.indexOf('--import-embedded-world') !== -1;
// --select-world：把某个世界书挂到"全局激活"上（原版 updateWorldInfoSettings 的第二个参数）。
// 只导入不挂载的话，卡里没有 extensions.world，原版就当作"没挂书"，一条都不注入。
const SELECT_WORLD = arg('select-world', null);
// --prompt-order：直接改原版的 prompt_order（数组顺序＝发送顺序，enabled=false 就是不发）。
// 用来证明"预设里的 prompt_order 真的会被按序执行"，而不只是"我们照着默认顺序拼"。
// 传一个 JSON 数组：[{"identifier":"scenario","enabled":true}, ...]，没列到的按原相对顺序追在后面。
const PROMPT_ORDER = arg('prompt-order', null) ? JSON.parse(arg('prompt-order')) : null;
// --persona-desc：人设描述（原版 power_user.persona_description）。默认位置 IN_PROMPT，
// 作为一条 system 消息进 systemPrompts —— P1-8 要钉死的正是"它落在 messages 的哪里"。
const PERSONA_DESC = arg('persona-desc', null);
// --persona-name：用户名（`{{user}}` 的来源，原版存在 name1）。走原版的 setUserName()。
const PERSONA_NAME = arg('persona-name', null);
// --chat0-mes：把原版内存里第一条消息（开场白）改成给定文本，再 Generate。
// 用来录"第一条消息里的宏会被替换"（R4，`<user>` / `{{user}}`）：原版在拼提示词前会
// 重新 substituteParams(chat[0].mes)（script.js:4490）。
const CHAT0_MES = arg('chat0-mes', null);
// --context / --response：设原版的 openai_max_context / openai_max_tokens（拼提示词时的预算来源）。
// 用来录"历史被裁剪"：预算 = context - response（原版 getMaxPromptTokens）。
const CONTEXT = arg('context', null) ? Number(arg('context')) : null;
const RESPONSE = arg('response', null) ? Number(arg('response')) : null;
// --turns "a|b|c"：不读 seed 文件，直接把这几句话依次发进去（每条都会生成一条助手回复 'ok'）。
const TURNS = arg('turns', null) ? String(arg('turns')).split('|') : null;
// --persona-position：人设描述的位置（原版 persona_description_positions 的数值：0/2/3/4/9）。
const PERSONA_POSITION = arg('persona-position', null) ? Number(arg('persona-position')) : null;
// --an-text / --an-depth / --an-role：作者注（原版存在 extension_prompts['2_floating_prompt']，
// 字段是 value / depth / role）。深度注入的位置要原版自己算，所以必须录出来。
const AN_TEXT = arg('an-text', null);
const AN_DEPTH = arg('an-depth', null) ? Number(arg('an-depth')) : null;
const AN_ROLE = arg('an-role', null) ? Number(arg('an-role')) : null;
const AN_INTERVAL = arg('an-interval', null) ? Number(arg('an-interval')) : null;
// 位置：0 = IN_PROMPT（并进系统提示）、1 = IN_CHAT（按 depth 插进聊天）、2 = BEFORE_PROMPT
const AN_POSITION = arg('an-position', null) ? Number(arg('an-position')) : null;
// --forbid-overrides "main,jailbreak"：给预设里这几条提示词打上 `forbid_overrides`，
// 让卡里的 system_prompt / post_history_instructions **顶不掉**预设正文（原版 openai.js:1498/1508）。
const FORBID_OVERRIDES = arg('forbid-overrides', null);
// --copy-world <fixtures 里的书路径>：录之前把这本书放进原版的 worlds/ 目录，
// 这样 `--select-world <书名>` 才有得挂（仓库里的书夹具原本不会出现在 vendor 里）。
const COPY_WORLD = arg('copy-world', null);
// --prompt-content '{"main":"…{{outlet::OUT}}…"}'：直接改原版预设里某几条提示词的正文，
// 用来录"提示词里引用了某个宏/出口"这种夹具。
const PROMPT_CONTENT = arg('prompt-content', null) ? JSON.parse(arg('prompt-content')) : null;
// --group-name：进一个**已经存在**的群聊（P2-1）。群文件要事先放在
// `vendor/SillyTavern/data/default-user/groups/<id>.json`（格式照 `/api/groups/create` 产出的那份）。
// ⚠️ 三条都是踩出来的：
//   1. `getContext().groups` 在页面刚起来时是空的 —— `getGroups()` 只在 `getCharacters()` 里被 await；
//   2. 群行在右侧抽屉里，抽屉默认收起 → 要先点 `#rightNavDrawerIcon`；
//   3. 首次进站有「Welcome」弹窗，会挡住点击 → 直接 `dialog.close()` 掉。
//   （直接调 `openGroupChat()` / `createNewGroupChat()` 在 headless 里会挂死，所以走 DOM 点击。）
const GROUP_NAME = arg('group-name', null);

if (COPY_WORLD) {
    const src = path.resolve(ROOT, COPY_WORLD);
    const name = path.basename(src);
    const dir = path.join(ROOT, 'vendor/SillyTavern/data/default-user/worlds');
    fs.mkdirSync(dir, { recursive: true });
    fs.copyFileSync(src, path.join(dir, name));
    console.log(`书已放进原版：worlds/${name}`);
}

// --swipes N：录**消息 swipe**（P0-6）。先正常生成一条，再对最后一条助手消息 swipe N 次。
// 为什么要这一步：原版把"被换掉的那一条"存进 `swipes[]`、并把 `swipe_id` 指向当前这条；
// 不看原版落盘的结构就实现 swipe 存储 = 猜。
const SWIPES = Number(arg('swipes', '0'));
// --continue：再调一次 Generate('continue')（P0-6）。原版"继续"不新增消息，是把文本接在
// 最后一条后面；要确认的是"它发出去的请求与普通生成差在哪"，所以两份请求体都要留下来比。
const DO_CONTINUE = process.argv.indexOf('--continue') !== -1;

// 每次录制都从「只有开场白」的干净聊天开始，否则上一轮生成的假回复会变成历史，
// 第二次录出来的 messages 就跟第一次不一样了（我踩过）。
const chatDir = path.join(ROOT, 'vendor/SillyTavern/data/default-user/chats', CHARACTER);
if (process.argv.indexOf('--keep-chat') === -1) {
    fs.rmSync(chatDir, { recursive: true, force: true });
}

// --seed：不直接写 JSONL（原版不认那种"手写聊天"），而是像用户一样把消息发进去：
// 设 textarea → Generate('normal')。助手回复由假 SSE 统一给 'ok'，所以每轮可复现。
// 多轮之后 capture 到的是最后一轮请求，历史里自然带上了前面几轮。
const SEEDED_TURNS = TURNS ?? (SEED
    ? JSON.parse(fs.readFileSync(path.resolve(ROOT, SEED), 'utf8')).userTurns
    : []);

async function loadPlaywright() {
    const candidates = [
        path.join(ROOT, 'vendor/SillyTavern/tests/node_modules/playwright/index.mjs'),
        path.join(ROOT, 'vendor/SillyTavern/tests/node_modules/@playwright/test/index.mjs'),
    ];
    for (const c of candidates) {
        if (fs.existsSync(c)) return await import(pathToFileURL(c).href);
    }
    throw new Error('没找到 playwright。先跑：cd vendor/SillyTavern/tests && npm ci');
}

const { chromium } = await loadPlaywright();

const browser = await chromium.launch({
    args: ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
});
const page = await browser.newPage();

if (process.env.DEBUG) {
    page.on('console', m => console.log('[page]', m.type(), m.text()));
    page.on('pageerror', e => console.log('[pageerror]', e.message));
}

try {
    await page.goto(ST_BASE, { waitUntil: 'domcontentloaded' });

    // 有些版本会先给登录页；默认用户没有密码，点一下就进
    if (await page.locator('body.login').count()) {
        const user = page.locator('#userList .userSelect').last();
        if (await user.count()) await user.click();
    }

    await page.waitForFunction('document.getElementById("preloader") === null', null, { timeout: 180000 });

    const skipWorldInfo = process.argv.indexOf('--no-wi') !== -1;

    const result = await page.evaluate(async ({ character, skipWorldInfo, userTurns, wiSettings, importEmbeddedWorld, selectWorld, promptOrder, swipes, doContinue, personaDesc, personaName, personaPosition, chat0Mes, maxContext, maxResponse, anText, anDepth, anRole, anInterval, anPosition, forbidOverrides, promptContent, groupName }) => {
        const S = await import('./script.js');
        const { getContext } = await import('./scripts/st-context.js');

        const readChars = () => getContext().characters || [];
        let chars = readChars();
        if (!chars.length && typeof S.getCharacters === 'function') {
            await S.getCharacters();
            chars = readChars();
        }
        if (!chars.length) {
            throw new Error('原版里没有角色卡。先放一张到 data/default-user/characters/，例如 Seraphina.png');
        }
        const idx = Math.max(0, chars.findIndex(c => c && c.name === character));
        const current = chars[Number(getContext().characterId)];
        if (!current || current.name !== character) {
            await S.selectCharacterById(String(idx));
        }

        // 群聊（P2-1）：刷新角色/群列表 → 展开右侧抽屉 → 关掉欢迎弹窗 → 点那个群
        if (groupName) {
            await S.getCharacters(); // 内部 await getGroups()，群才会进内存、进 DOM
            await new Promise(r => setTimeout(r, 800));
            document.getElementById('rightNavDrawerIcon')?.click();
            await new Promise(r => setTimeout(r, 800));
            document.querySelectorAll('dialog.popup').forEach(d => { try { d.close(); } catch { } });
            const rows = Array.from(document.querySelectorAll('.group_select'));
            if (!rows.length) throw new Error('DOM 里没有群行（群文件放对了吗？）');
            const target = rows.find(el => el.querySelector('.ch_name')?.textContent?.trim() === groupName) ?? rows[0];
            target.click();
            await new Promise(r => setTimeout(r, 2500));
            if (!getContext().groupId) throw new Error('点完群行没进群');
        }

        // 世界书全局开关要在第一次 Generate 之前设好（模块级变量，设完即生效）
        const WI = await import('./scripts/world-info.js');
        if (importEmbeddedWorld) {
            await WI.importEmbeddedWorldInfo(true);
            await new Promise(r => setTimeout(r, 500));
        }
        if (selectWorld) {
            WI.updateWorldInfoSettings({}, [selectWorld]);
        }
        if (wiSettings) {
            WI.updateWorldInfoSettings(wiSettings, selectWorld ? [selectWorld] : undefined);
        }
        // main_api 由页面上的 #main_api 下拉框驱动（没有导出的 setter），默认可能不是 openai。
        // 直接把 select 设成 openai 并触发 change，走原版自己的初始化路径。
        const apiSel = document.getElementById('main_api');
        if (apiSel && apiSel.value !== 'openai') {
            apiSel.value = 'openai';
            apiSel.dispatchEvent(new Event('change', { bubbles: true }));
            await new Promise(r => setTimeout(r, 500));
        }

        // prompt_order：promptManager 是 openai.js 的导出（live binding），
        // 它读的就是 serviceSettings.prompt_order 里那个**活数组**，所以原地重排即可。
        let appliedOrder = null;
        if (promptOrder) {
            const AI = await import('./scripts/openai.js');
            const pm = AI.promptManager;
            if (!pm) throw new Error('promptManager 还没初始化（openai 后端没切过去？）');
            const entries = pm.getPromptOrderForCharacter(pm.activeCharacter);
            const byId = new Map(entries.map(e => [e.identifier, e]));
            const next = [];
            for (const item of promptOrder) {
                const entry = byId.get(item.identifier);
                if (!entry) throw new Error('未知的 prompt identifier: ' + item.identifier);
                entry.enabled = item.enabled !== false;
                next.push(entry);
            }
            for (const entry of entries) {
                if (!next.includes(entry)) next.push(entry);
            }
            entries.length = 0;
            entries.push(...next);
            appliedOrder = entries.map(e => ({ identifier: e.identifier, enabled: e.enabled }));
        }

        // 人设（P1-8）：描述与用户名都要在 Generate 之前设进原版的活对象里。
        // 注意 `persona_description_positions` 默认是 IN_PROMPT(0)，那条描述会作为
        // 一条 system 消息被塞进 systemPrompts —— 位置对齐只能靠这份夹具，不能猜。
        // 作者注：**不能**直接塞 extension_prompts —— 原版每一轮由 authors-note 的
        // setFloatingPrompt() 按 chat_metadata（interval / position / depth / role）重算，
        // 直接赋值要么被覆盖、要么 interval 判定不通过（= 一条都不注入）。
        if (promptContent) {
            const OAI = await import('./scripts/openai.js');
            for (const [id, text] of Object.entries(promptContent)) {
                const prompt = OAI.promptManager?.getPromptById(id);
                if (!prompt) throw new Error('没有这条提示词：' + id);
                prompt.content = text;
            }
        }
        if (forbidOverrides) {
            // 这些提示词对象是 live 的（PromptManager 每轮按它组装），改了立刻生效
            const OAI = await import('./scripts/openai.js');
            for (const id of String(forbidOverrides).split(',').map(x => x.trim()).filter(Boolean)) {
                const prompt = OAI.promptManager?.getPromptById(id);
                if (!prompt) throw new Error('没有这条提示词：' + id);
                prompt.forbid_overrides = true;
            }
        }
        if (anText != null) {
            const AN = await import('./scripts/authors-note.js');
            const md = getContext().chatMetadata;
            md[AN.metadata_keys.prompt] = anText;
            md[AN.metadata_keys.interval] = anInterval ?? 1;
            md[AN.metadata_keys.depth] = anDepth ?? 4;
            md[AN.metadata_keys.position] = anPosition ?? 1; // IN_CHAT
            md[AN.metadata_keys.role] = anRole ?? 0;
            const el = document.getElementById('extension_floating_prompt');
            if (el) el.value = anText;
            AN.setFloatingPrompt();
        }
        if (personaDesc != null || personaName != null || personaPosition != null) {
            const pu = getContext().powerUserSettings;
            if (personaDesc != null) pu.persona_description = personaDesc;
            if (personaPosition != null) pu.persona_description_position = personaPosition;
            if (personaName != null && typeof S.setUserName === 'function') {
                S.setUserName(personaName, { toastPersonaNameChange: false });
            }
        }

        // 预算：上下文与回复长度（原版 getMaxPromptTokens = context - response）
        if (maxContext != null || maxResponse != null) {
            const OAI = await import('./scripts/openai.js');
            if (maxContext != null) OAI.oai_settings.openai_max_context = maxContext;
            if (maxResponse != null) OAI.oai_settings.openai_max_tokens = maxResponse;
        }

        // Generate 在 online_status === 'no_connection' 时会直接早退（它以为后端没连上）。
        // 我们拦截了 fetch，本来就不会真发出去，所以这里只是把它"骗"成已连接。
        if (typeof S.setOnlineStatus === 'function') {
            S.setOnlineStatus('mock-model');
        }

        // 选中后聊天是异步加载的，等它真的有消息再继续
        for (let i = 0; i < 40 && !(getContext().chat?.length > 0); i++) {
            await new Promise(r => setTimeout(r, 250));
        }
        // 录宏替换：改内存里的第一条（原版 Generate 会把它当 chat[0] 再 substituteParams 一次）
        if (chat0Mes != null) {
            const chat = getContext().chat;
            if (!chat?.length) throw new Error('chat0-mes：聊天还没加载出来');
            chat[0].mes = chat0Mes;
        }

        const captured = [];
        const allCalls = [];
        const originalFetch = window.fetch;
        window.fetch = async (input, init = {}) => {
            const url = typeof input === 'string' ? input : (input?.url ?? '');
            allCalls.push({ url, method: init?.method ?? 'GET' });
            if (url.includes('/api/backends/chat-completions/generate')) {
                captured.push({ url, body: JSON.parse(init.body) });
                const sse = 'data: {"choices":[{"delta":{"content":"ok"},"index":0}]}\n\ndata: [DONE]\n\n';
                return new Response(sse, { status: 200, headers: { 'Content-Type': 'text/event-stream' } });
            }
            return originalFetch(input, init);
        };

        let error = null;
        try {
            // skipWIAN：跳过世界书激活。P0 只需要"卡 → 提示词"这条主干，
            // 世界书属于 P1，混在同一个夹具里会让两边的失败分不清是谁的。
            const setTextarea = (text) => {
                const el = document.getElementById('send_textarea');
                el.value = text;
                el.dispatchEvent(new Event('input', { bubbles: true }));
            };

            for (const turn of userTurns) {
                setTextarea(turn);
                await S.Generate('normal', { skipWIAN: skipWorldInfo });
            }
            if (!userTurns.length) {
                await S.Generate('normal', { skipWIAN: skipWorldInfo });
            }
            // P0-6：先有一条助手消息，再对它连续 swipe —— 原版会把换掉的那条存进 swipes[]
            for (let i = 0; i < swipes; i++) {
                await S.Generate('swipe', { skipWIAN: skipWorldInfo });
            }
            if (doContinue) {
                await S.Generate('continue', { skipWIAN: skipWorldInfo });
            }
        } catch (e) {
            error = String(e?.message ?? e);
        } finally {
            window.fetch = originalFetch;
        }

        const context = getContext();
        // 世界书预算 = round(wi_budget% * maxPromptTokens)，必须记下来，否则测试只能猜上下文长度
        let maxPromptTokens = null;
        try { maxPromptTokens = typeof S.getMaxPromptTokens === 'function' ? S.getMaxPromptTokens() : null; } catch { }
        return {
            maxPromptTokens,
            appliedOrder,
            captured,
            allCalls,
            error,
            mainApi: S.main_api,
            chat: context.chat ?? [],
            context: {
                name1: context.name1,
                name2: context.name2,
                characterId: context.characterId,
                chatId: context.chatId,
                chatLength: context.chat?.length ?? 0,
            },
        };
    }, { character: CHARACTER, skipWorldInfo, userTurns: SEEDED_TURNS, wiSettings: WI_SETTINGS, importEmbeddedWorld: IMPORT_EMBEDDED, selectWorld: SELECT_WORLD, promptOrder: PROMPT_ORDER, swipes: SWIPES, doContinue: DO_CONTINUE, personaDesc: PERSONA_DESC, personaName: PERSONA_NAME, personaPosition: PERSONA_POSITION, chat0Mes: CHAT0_MES, maxContext: CONTEXT, maxResponse: RESPONSE, anText: AN_TEXT, anDepth: AN_DEPTH, anRole: AN_ROLE, anInterval: AN_INTERVAL, anPosition: AN_POSITION, forbidOverrides: FORBID_OVERRIDES, promptContent: PROMPT_CONTENT, groupName: GROUP_NAME });

    if (!result.captured.length) {
        throw new Error(`没抓到请求。Generate 的错误：${result.error ?? '（无）'}\n上下文：${JSON.stringify(result.context)}\n期间发生的请求：${JSON.stringify(result.allCalls)}`);
    }

    if (DUMP_CHAT) {
        const dumpPath = path.resolve(ROOT, DUMP_CHAT);
        fs.mkdirSync(path.dirname(dumpPath), { recursive: true });
        fs.writeFileSync(dumpPath, JSON.stringify(result.chat, null, 2) + '\n');
        console.log(`OK  ${path.relative(ROOT, dumpPath)}  (${result.chat.length} 条消息)`);
    }

    const last = result.captured.at(-1);
    const fixture = {
        _meta: {
            stVersion: readStVersion(),
            capturedAt: new Date().toISOString(),
            endpoint: last.url,
            how: 'playwright + window.fetch 拦截，调用原版 Generate("normal")' +
                (SWIPES > 0 ? ` + Generate("swipe") x${SWIPES}` : ''),
            swipes: SWIPES,
            continued: DO_CONTINUE,
            character: CHARACTER,
            world: SELECT_WORLD,
            wiSettings: WI_SETTINGS,
            maxPromptTokens: result.maxPromptTokens,
            promptOrder: result.appliedOrder,
            context: result.context,
            userTurns: SEEDED_TURNS,
            generateError: result.error,
        },
        request: last.body,
    };

    const outPath = path.resolve(ROOT, OUT);
    fs.mkdirSync(path.dirname(outPath), { recursive: true });
    fs.writeFileSync(outPath, JSON.stringify(fixture, null, 2) + '\n');
    console.log(`OK  ${path.relative(ROOT, outPath)}`);
    console.log(`    messages: ${last.body.messages?.length ?? '?'} 条, body keys: ${Object.keys(last.body).join(', ')}`);
} finally {
    await browser.close();
}

function readStVersion() {
    try {
        return JSON.parse(fs.readFileSync(path.join(ROOT, 'vendor/SillyTavern/package.json'), 'utf8')).version;
    } catch {
        return null;
    }
}
