/**
 * 根据 mcwws/economy/database/items.yml 批量生成 UltimateShop 商店商品。
 * 按 Java 26.3 原版创造物品栏生成分类和顺序。
 * 用法: node plugins/Skript/scripts/web/scripts/sync-ultimateshop-from-items.js
 */
const fs = require('fs');
const path = require('path');
const yaml = require('js-yaml');

const ROOT = path.join(__dirname, '..', '..', '..', '..', '..');
const ITEMS_DB = path.join(ROOT, 'plugins', 'Skript', 'scripts', 'mcwws', 'economy', 'database', 'items.yml');
const SHOPS_DIR = path.join(ROOT, 'plugins', 'UltimateShop', 'shops');
const MENUS_DIR = path.join(ROOT, 'plugins', 'UltimateShop', 'menus');
const EXAMPLE_MENU_FILE = path.join(MENUS_DIR, 'example-shop-menu.yml');
const MAPPING_PATH = path.join(__dirname, '..', 'mcwws', 'ultimateshop_mappings.yml');
const TABS_JSON = path.join(__dirname, '..', 'mcwws', 'creative_tabs_26.3.json');

const VANILLA_TAB_ORDER = [
    'building',
    'colored',
    'natural',
    'functional',
    'redstone',
    'tools',
    'combat',
    'food',
    'ingredients'
];

const SHOP_META = {
    building: { shopName: '{lang:building-shop-name}', menu: 'example-shop-menu' },
    colored: { shopName: '{lang:colored-shop-name}', menu: 'example-shop-menu' },
    natural: { shopName: '{lang:natural-shop-name}', menu: 'example-shop-menu' },
    functional: { shopName: '{lang:functional-shop-name}', menu: 'example-shop-menu' },
    redstone: { shopName: '{lang:redstone-shop-name}', menu: 'example-shop-menu' },
    tools: { shopName: '{lang:tools-shop-name}', menu: 'example-shop-menu' },
    combat: { shopName: '{lang:combat-shop-name}', menu: 'example-shop-menu' },
    food: { shopName: '{lang:food-shop-name}', menu: 'example-shop-menu' },
    ingredients: { shopName: '{lang:ingredients-shop-name}', menu: 'example-shop-menu' },
    brewing: { shopName: '{lang:brewing-shop-name}', menu: 'example-shop-menu' },
    enchantments: { shopName: '{lang:enchantments-shop-name}', menu: 'example-shop-menu' },
    mcwws: { shopName: '{lang:mcwws-shop-name}', menu: 'example-shop-menu' },
    daily: { shopName: '{lang:daily-shop-name}', menu: 'daily-shop-menu' },
    example: { shopName: 'Example Shop', menu: 'example-shop-menu' }
};

/** 26.2 改名后，物价表仍用旧 ID 时对回创造栏位置 */
const CREATIVE_ID_ALIASES = {
    dry_short_grass: 'short_dry_grass',
    dry_tall_grass: 'tall_dry_grass'
};

const LEFTOVER_TAB = {
    goat_horn: 'ingredients',
    ominous_bottle: 'ingredients',
    suspicious_stew: 'food',
    firework_rocket: 'tools',
    cut_sandstone_slab: 'building',
    creaking_heart: 'functional',
    short_dry_grass: 'natural',
    tall_dry_grass: 'natural'
};

const PRESERVE_SHOPS = new Set(['daily', 'example']);
const GENERATED_SHOPS = new Set([
    ...VANILLA_TAB_ORDER,
    'brewing',
    'enchantments',
    'mcwws'
]);

function normalizeId(id) {
    return String(id || '').trim().toLowerCase().replace(/-/g, '_');
}

function pricedShopId(creativeId, pricedSet) {
    const id = normalizeId(creativeId);
    if (pricedSet.has(id)) return id;
    const aliased = CREATIVE_ID_ALIASES[id];
    if (aliased && pricedSet.has(aliased)) return aliased;
    return null;
}

function leftoverShopForItem(itemId, category) {
    const id = normalizeId(itemId);
    const cat = String(category || '').toLowerCase();
    if (cat === 'enchantments') return 'enchantments';
    if (cat === 'brewing') return 'brewing';
    if (cat === 'mcwws') return 'mcwws';
    if (id.endsWith('_map')) return 'tools';
    return LEFTOVER_TAB[id] || 'ingredients';
}

function buildProductEntry(itemId) {
    const mat = normalizeId(itemId).toUpperCase();
    return {
        'price-mode': 'CLASSIC_ALL',
        'product-mode': 'CLASSIC_ALL',
        products: {
            1: {
                material: mat,
                amount: 1
            }
        },
        'buy-prices': {
            1: {
                'economy-plugin': 'Vault',
                amount: `%mcwws.price_buy_${normalizeId(itemId)}%`,
                placeholder: '{amount}$',
                'start-apply': 0
            }
        },
        'sell-prices': {
            1: {
                'economy-plugin': 'Vault',
                amount: `%mcwws.price_sell_${normalizeId(itemId)}%`,
                placeholder: '{amount}$',
                'start-apply': 0
            }
        }
    };
}

/** 第一行功能键占用 f/s/4/3/5/0/x；后五行 5×9 商品槽避开这些字符 */
const LAYOUT_PRODUCT_SLOTS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdeghijklmnopqrtu'.split('');
const SLOTS_PER_PAGE = LAYOUT_PRODUCT_SLOTS.length;
const SHOP_FUNCTION_ROW = 'fs043500x';
const PREV_PAGE_BTN = '4';
const NEXT_PAGE_BTN = '5';

function slotId(index) {
    const i = Number(index);
    if (i >= 1 && i <= SLOTS_PER_PAGE) {
        return LAYOUT_PRODUCT_SLOTS[i - 1];
    }
    return `p${i}`;
}

function chunkArray(list, size) {
    const chunks = [];
    for (let i = 0; i < list.length; i += size) {
        chunks.push(list.slice(i, size + i));
    }
    return chunks;
}

function buildProductLayoutRows(itemCount) {
    const rows = [];
    let i = 0;
    for (let r = 0; r < 5; r++) {
        let row = '';
        for (let c = 0; c < 9; c++) {
            row += i < itemCount ? LAYOUT_PRODUCT_SLOTS[i] : '0';
            i += 1;
        }
        rows.push(row);
    }
    return rows;
}

function slimefunPageButton(kind, enabled, targetShopId) {
    const isPrev = kind === 'prev';
    const displayItem = enabled
        ? {
            material: 'LIME_STAINED_GLASS_PANE',
            name: isPrev ? '{lang:previous-page-button}' : '{lang:next-page-button}',
            'custom-model-data': isPrev ? 2200007 : 2200009
        }
        : {
            material: 'BLACK_STAINED_GLASS_PANE',
            name: isPrev ? '{lang:previous-page-button}' : '{lang:next-page-button}',
            'custom-model-data': isPrev ? 2200008 : 2200010
        };
    const button = { 'display-item': displayItem };
    if (enabled && targetShopId) {
        button.actions = {
            1: {
                type: 'shop_menu',
                shop: targetShopId
            }
        };
    }
    return button;
}

function writeShopMenuFile(menuName, itemCount) {
    const template = fs.readFileSync(EXAMPLE_MENU_FILE, 'utf8');
    const rows = [SHOP_FUNCTION_ROW, ...buildProductLayoutRows(itemCount)];
    const layoutYaml = `layout:\n${rows.map((row) => `  - '${row}'`).join('\n')}\n`;
    const updated = template.replace(/^layout:\n(?: {2}- .+\n)+/m, layoutYaml);
    if (updated === template) {
        throw new Error(`无法写入商店菜单 ${menuName}：未匹配到 example-shop-menu.yml 的 layout 块`);
    }
    fs.writeFileSync(path.join(MENUS_DIR, `${menuName}.yml`), updated, 'utf8');
}

function deleteStaleShopMenus(shopId, keepMenuFiles) {
    const prefix = `shop-menu-${shopId}`;
    fs.readdirSync(MENUS_DIR)
        .filter((name) => name.startsWith(prefix) && name.endsWith('.yml'))
        .forEach((name) => {
            if (keepMenuFiles.has(name)) return;
            fs.unlinkSync(path.join(MENUS_DIR, name));
            console.log(`删除旧菜单 ${name}`);
        });
}

function buildShopDoc(shopId, itemIds, options = {}) {
    const meta = SHOP_META[shopId] || {
        shopName: shopId,
        menu: 'example-shop-menu'
    };
    const pageIndex = Number(options.pageIndex) || 0;
    const totalPages = Number(options.totalPages) || 1;
    const prevShopId = options.prevShopId || null;
    const nextShopId = options.nextShopId || null;
    const menuName = options.menuName || meta.menu;
    const pageLabel = totalPages > 1 ? ` (${pageIndex + 1}/${totalPages})` : '';

    const items = {};
    itemIds.forEach((itemId, idx) => {
        items[slotId(idx + 1)] = buildProductEntry(itemId);
    });

    const doc = {
        settings: {
            menu: menuName,
            'buy-more': true,
            'shop-name': `${meta.shopName}${pageLabel}`,
            'hide-message': false,
            'secret-shop-items': shopId === 'mcwws',
            'allow-favourite': true
        },
        items
    };

    const hasPrev = pageIndex > 0 && !!prevShopId;
    const hasNext = !!nextShopId;
    // 只覆盖翻页按钮。不要在这里写 layout：UltimateShop 会把 menu-settings
    // 合并进批量购买菜单，layout 一旦被商店页覆盖，数量按钮会全部消失。
    doc.settings['menu-settings'] = {
        buttons: {
            [PREV_PAGE_BTN]: slimefunPageButton('prev', hasPrev, prevShopId),
            [NEXT_PAGE_BTN]: slimefunPageButton('next', hasNext, nextShopId)
        }
    };

    return doc;
}

function shopPageFileName(shopId, pageIndex) {
    return pageIndex === 0 ? `${shopId}.yml` : `${shopId}__p${pageIndex + 1}.yml`;
}

function shopPageId(shopId, pageIndex) {
    return pageIndex === 0 ? shopId : `${shopId}__p${pageIndex + 1}`;
}

function writeShopPages(shopId, itemIds) {
    const unique = [];
    const seen = new Set();
    itemIds.forEach((itemId) => {
        const id = normalizeId(itemId);
        if (!id || seen.has(id)) return;
        seen.add(id);
        unique.push(id);
    });
    if (unique.length === 0) return 0;

    const pages = chunkArray(unique, SLOTS_PER_PAGE);
    const stalePattern = new RegExp(`^${shopId}(__p\\d+)?\\.yml$`);
    fs.readdirSync(SHOPS_DIR)
        .filter((name) => stalePattern.test(name))
        .forEach((name) => fs.unlinkSync(path.join(SHOPS_DIR, name)));

    const keepMenuFiles = new Set();
    pages.forEach((pageItems, pageIndex) => {
        const prevShopId = pageIndex > 0 ? shopPageId(shopId, pageIndex - 1) : null;
        const nextShopId = pageIndex < pages.length - 1 ? shopPageId(shopId, pageIndex + 1) : null;
        const fullPage = pageItems.length >= SLOTS_PER_PAGE;
        const meta = SHOP_META[shopId] || { menu: 'example-shop-menu' };
        const menuName = fullPage ? meta.menu : `shop-menu-${shopPageId(shopId, pageIndex)}`;
        if (!fullPage) {
            writeShopMenuFile(menuName, pageItems.length);
            keepMenuFiles.add(`${menuName}.yml`);
        }
        const doc = buildShopDoc(shopId, pageItems, {
            pageIndex,
            totalPages: pages.length,
            prevShopId,
            nextShopId,
            menuName
        });
        const outPath = path.join(SHOPS_DIR, shopPageFileName(shopId, pageIndex));
        fs.writeFileSync(outPath, yaml.dump(doc, { lineWidth: 120, noRefs: true }), 'utf8');
    });
    deleteStaleShopMenus(shopId, keepMenuFiles);

    const pageInfo = pages.length > 1 ? ` (${pages.length} 页)` : '';
    console.log(`${shopId}.yml → ${unique.length} 个商品${pageInfo}`);
    return unique.length;
}

function writeMappingsFromShops() {
    const mappings = {};
    fs.readdirSync(SHOPS_DIR)
        .filter((name) => name.endsWith('.yml'))
        .sort()
        .forEach((name) => {
            const shopId = name.replace(/\.yml$/, '');
            if (PRESERVE_SHOPS.has(shopId.replace(/__p\d+$/, ''))) return;
            const doc = yaml.load(fs.readFileSync(path.join(SHOPS_DIR, name), 'utf8')) || {};
            const items = doc.items || {};
            Object.keys(items).forEach((slot) => {
                const def = items[slot];
                const products = def && def.products;
                const first = products && (products[1] || products['1']);
                const material = first && first.material;
                const id = normalizeId(material);
                if (!id || mappings[id]) return;
                mappings[id] = {
                    shop: shopId,
                    item: String(slot),
                    amount: 1
                };
            });
        });
    const header = '# UltimateShop 映射（由 sync-ultimateshop-from-items.js 根据 shops/*.yml 生成）\n# shop = 商店 ID，item = 该商店 yml 中的槽位字母\n# 沉浸式创造 / 选块购买 / 网页下单都读这份清单\n\n';
    fs.writeFileSync(MAPPING_PATH, header + yaml.dump(mappings, { lineWidth: 120, noRefs: true }), 'utf8');
    console.log(`ultimateshop_mappings.yml → ${Object.keys(mappings).length} 个可购物品`);
    return Object.keys(mappings).length;
}

function deleteRetiredShops() {
    const keepPrefixes = new Set([...PRESERVE_SHOPS, ...GENERATED_SHOPS]);
    fs.readdirSync(SHOPS_DIR)
        .filter((name) => name.endsWith('.yml'))
        .forEach((name) => {
            const base = name.replace(/__p\d+\.yml$/, '.yml').replace(/\.yml$/, '');
            if (keepPrefixes.has(base)) return;
            fs.unlinkSync(path.join(SHOPS_DIR, name));
            console.log(`删除旧商店 ${name}`);
        });
}

function main() {
    const itemsDb = yaml.load(fs.readFileSync(ITEMS_DB, 'utf8'));
    const tabsDoc = JSON.parse(fs.readFileSync(TABS_JSON, 'utf8'));
    const pricedSet = new Set();
    const categoryOf = {};
    Object.keys(itemsDb).forEach((itemId) => {
        const row = itemsDb[itemId];
        if (!row || row.unit_buy == null) return;
        const id = normalizeId(itemId);
        pricedSet.add(id);
        categoryOf[id] = row.category;
    });

    const inVanillaTabs = new Set();
    const shopBuckets = {};
    const ensureBucket = (shopId) => {
        if (!shopBuckets[shopId]) shopBuckets[shopId] = [];
        return shopBuckets[shopId];
    };

    // 与创造栏一致：同一物品可出现在多个分页，价格相同。
    VANILLA_TAB_ORDER.forEach((tabId) => {
        const list = tabsDoc.tabs[tabId] || [];
        list.forEach((creativeId) => {
            const shopItemId = pricedShopId(creativeId, pricedSet);
            if (!shopItemId) return;
            inVanillaTabs.add(shopItemId);
            ensureBucket(tabId).push(shopItemId);
        });
    });

    [...pricedSet].sort((a, b) => a.localeCompare(b)).forEach((itemId) => {
        if (inVanillaTabs.has(itemId)) return;
        ensureBucket(leftoverShopForItem(itemId, categoryOf[itemId])).push(itemId);
    });

    deleteRetiredShops();

    let total = 0;
    Object.keys(shopBuckets).sort().forEach((shopId) => {
        if (PRESERVE_SHOPS.has(shopId)) return;
        total += writeShopPages(shopId, shopBuckets[shopId]);
    });

    const mapped = writeMappingsFromShops();
    console.log(`\n完成：${pricedSet.size} 个有价物品，商店上架 ${total} 条（创造栏多标签重复 ${total - pricedSet.size} 条；映射 ${mapped}；已跳过 daily / example）。`);
}

main();
