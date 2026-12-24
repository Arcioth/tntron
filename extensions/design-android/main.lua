-- Android: soft shapes and big targets in tones of one colour, so tntron feels like part of the phone.

local d = tntron.design

local function player(wave, cover_pad, corner)
    return
        d.cover{ shape = "wave12", weight = 1, pad = cover_pad, words = 43 },
        d.title{ size = 34, tight = -0.022, sub = 18, pad = { corner, 4, corner - 4, 0 } },
        d.seek{ style = "wave", height = 44, pad = { corner, 10, corner, 0 } },
        d.time{ size = 14, pad = { corner, 0, corner, 12 } },
        d.buttons{ style = "group", size = 92, pad = { corner - 4, 0, corner - 4, 0 }, "prev", "play", "next" }
end

local function now()
    local cover, title, seek, time, buttons = player(true, { 26, 8, 26, 8 }, 24)
    return d.page{ id = "now", label = "Song", icon = "play", nav = false, d.column{
        d.row{ arrange = "between", pad = { 14, 6, 14, 0 }, d.icon{ id = "close" }, d.device{}, d.icon{ id = "like" } },
        cover, title, seek, time, buttons,
        d.volume{ when = "pc", pad = { 4, 14, 4, 0 } },
        d.buttons{ style = "tray", pad = { 20, 18, 20, 18 }, "shuffle", "repeat", "loop", "lyrics", "sleep", "sound" },
        d.space{ height = "bottom" } } }
end

local library = d.scroll{ weight = 1,
    d.heading{ text = "Library", "queue" },
    d.search{},
    d.folders{ style = "carousel" },
    d.songs{ of = "all" } }

local function sound(tall)
    return d.scroll{ weight = 1,
        d.heading{ text = "Sound" },
        d.presets{},
        d.eq{ tall = tall, pad = { 0, 20, 0, 18 } },
        d.slider{ what = "speed", pad = { 0, 0, 0, 8 } },
        d.slider{ what = "pitch", pad = { 0, 0, 0, 8 } },
        d.slider{ what = "spatial" } }
end

local settings = d.scroll{ weight = 1,
    d.heading{ text = "Settings" },
    d.functions{ columns = 2 },
    d.settings{} }

function on_load()
    local cover, title, seek, time, buttons = player(true, { 36, 4, 36, 8 }, 34)
    tntron.designs.register{
        slug = "android",
        label = "Android",
        about = "Soft shapes and big buttons, like the rest of your phone.",
        skin = { family = "soft" },

        phone = { pages = {
            d.page{ id = "lib", label = "Library", icon = "folder", d.column{ library, d.mini{}, d.nav{} } },
            d.page{ id = "sound", label = "Sound", icon = "sliders", d.column{ sound(236), d.mini{}, d.nav{} } },
            d.page{ id = "set", label = "Settings", icon = "gear", d.column{ settings, d.mini{}, d.nav{} } },
            now(),
        } },

        -- Pages in the middle, the player always open in a card on the right.
        tablet = {
            frame = d.row{ align = "top",
                d.nav{ style = "rail" },
                d.slot{ weight = 1, height = "100%", pad = { 8, 0, 8, 0 } },
                d.column{ width = 480, height = "100%", margin = 20, color = "key", radius = 40, pad = { 0, 20, 0, 0 },
                    d.row{ arrange = "between", pad = { 20, 0, 20, 0 }, d.device{}, d.icon{ id = "like" } },
                    cover, title, seek, time, buttons,
                    d.volume{ when = "pc", pad = { 12, 14, 12, 0 } },
                    d.buttons{ style = "tray", color = "line", pad = { 30, 18, 30, 26 }, "shuffle", "repeat", "loop", "lyrics", "sleep", "queue" } } },
            pages = { d.page{ id = "now", label = "Library", icon = "folder", nav = false, library } },
        },
    }
end
