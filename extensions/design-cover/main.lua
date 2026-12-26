-- Cover: the picture fills the screen and runs out into its own darkest colour. Big wide letters, one round button.

local d = tntron.design

local function player(share, dock)
    return d.box{
        d.backdrop{ fill = true, share = share },
        d.column{ fill = true, safe = true,
            d.row{ arrange = "between", pad = { 14, 8, 14, 0 }, d.device{}, d.row{ d.icon{ id = "loop" }, d.icon{ id = "like" } } },
            d.space{ weight = 1, when = "nolyrics" },
            d.lyrics{ weight = 1, when = "lyrics", words = 30, pad = { 20, 0, 20, 0 } },
            d.title{ size = 44, lines = 2, sub = 17, subgap = 7, pad = { 22, 0, 22, 0 } },
            d.buttons{ style = "round", size = 82, pad = { 20, 18, 20, 12 }, "shuffle", "prev", "play", "next", "repeat" },
            d.seek{ style = "line", pad = { 22, 0, 22, 0 } },
            d.time{ size = 13, pad = { 22, 0, 22, 10 } },
            d.volume{ when = "pc", style = "icon", pad = { 2, 0, 2, 10 } },
            d.chips{ pad = { 0, 0, 0, 14 }, "lyrics", "queue", "sleep" },
            dock and d.row{ arrange = "center", d.nav{} } or d.space{ height = 14 } } }
end

-- Lists run on under the floating bar.
local function page(id, label, icon, list)
    list.fill, list.bottom, list.under = true, 160, true
    return d.page{ id = id, label = label, icon = icon, d.box{
        d.scroll(list),
        d.column{ place = "bottom", align = "center", width = "100%", fade = true, pad = { 0, 26, 0, 0 }, d.mini{}, d.nav{} } } }
end

function on_load()
    local big = player(0.66, false)
    big.width, big.height = "46%", "100%"
    tntron.designs.register{
        slug = "cover",
        label = "Cover",
        about = "The cover fills the whole screen.",
        skin = { family = "cover" },

        phone = { pages = {
            d.page{ id = "now", label = "Player", icon = "play", edge = true, player(0.62, true) },
            page("lib", "Library", "folder", { d.heading{ text = "Library", "queue", "search" }, d.folders{ style = "tiles" } }),
            page("sound", "Sound", "sliders", { d.heading{ text = "Sound" }, d.presets{}, d.eq{ tall = 176, pad = { 0, 18, 0, 16 } },
                d.slider{ what = "speed" }, d.slider{ what = "pitch", pad = { 0, 10, 0, 0 } }, d.slider{ what = "spatial", pad = { 0, 10, 0, 0 } } }),
            page("set", "Settings", "gear", { d.heading{ text = "Settings" }, d.themes{ pad = { 0, 0, 0, 16 } }, d.functions{ columns = 2 }, d.settings{} }),
        } },

        tablet = {
            frame = d.row{ big, d.slot{ weight = 1, height = "100%" } },
            pages = {
                d.page{ id = "now", label = "Up next", icon = "queue", d.box{
                    d.scroll{ fill = true, bottom = 110, under = true, d.songs{ of = "folder", name = true } },
                    d.column{ place = "bottom", align = "center", width = "100%", fade = true, pad = { 0, 26, 0, 0 }, d.nav{} } } },
            },
        },
    }
end
