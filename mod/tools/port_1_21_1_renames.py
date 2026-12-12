"""The mechanical part of porting main's (26.3, Fabric) code to 1.21.1's common project: renames of
vanilla classes and methods 1.21.1 names otherwise, and Fabric API calls swapped for
dev.terraintool.platform's. Kept for bringing a big change from main over (run on the files it touches,
from mod/: python -I tools/port_1_21_1_renames.py <file or dir>...); small picks are fixed by hand.
Running it twice changes nothing more."""
import os, re, sys

WORD = [
    # 26.3 / 1.21.11 renamed ResourceLocation to Identifier.
    (r'\bnet\.minecraft\.resources\.Identifier\b', 'net.minecraft.resources.ResourceLocation'),
    (r'\bIdentifier\b', 'ResourceLocation'),
    (r'\bEntitySpawnReason\b', 'MobSpawnType'),
    (r'\bLilyPadBlock\b', 'WaterlilyBlock'),
    (r'\bSnowyBlock\b', 'SnowyDirtBlock'),
    (r'\bVegetationBlock\b', 'BushBlock'),
]
PLAIN = [
    ('import net.minecraft.world.entity.MobSpawnType;', 'import net.minecraft.world.entity.MobSpawnType;'),
    ('import net.minecraft.world.entity.EntitySpawnReason;', 'import net.minecraft.world.entity.MobSpawnType;'),
    ('.noCollision()', '.noCollission()'),
    ('.identifier()', '.location()'),
    ('FabricLoader.getInstance().getGameDir()', 'dev.terraintool.platform.Platform.get().gameDir()'),
    ('FabricLoader.getInstance().getConfigDir()', 'dev.terraintool.platform.Platform.get().configDir()'),
    ('net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded(', 'dev.terraintool.platform.Platform.get().isModLoaded('),
    ('FabricLoader.getInstance().isModLoaded(', 'dev.terraintool.platform.Platform.get().isModLoaded('),
    ('FlammableBlockRegistry.getDefaultInstance().add(', 'dev.terraintool.platform.Platform.get().flammable('),
    ('ClientTickEvents.END_CLIENT_TICK.register(', 'dev.terraintool.platform.ClientEvents.END_TICK.add('),
    ('ClientTickEvents.START_CLIENT_TICK.register(', 'dev.terraintool.platform.ClientEvents.START_TICK.add('),
    ('ServerTickEvents.END_SERVER_TICK.register(', 'dev.terraintool.platform.Events.END_SERVER_TICK.add('),
    ('ClientReceiveMessageEvents.GAME.register((message, overlay) -> ', 'dev.terraintool.platform.ClientEvents.MESSAGE.add(message -> '),
    ('ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> ', 'dev.terraintool.platform.Events.AFTER_DAMAGE.add((entity, source, taken) -> '),
    ('ScreenEvents.AFTER_INIT.register((mc, screen, width, height) -> ', 'dev.terraintool.platform.ClientEvents.SCREEN_INIT.add((mc, screen) -> '),
    ('Screens.getWidgets(', 'dev.terraintool.client.Widgets.of('),
    # The client's screen, HUD, main target and camera were reached through other objects before 26.x.
    ('mc.gui.screen()', 'mc.screen'),
    ('mc.gui.setScreen(', 'mc.setScreen('),
    ('mc.gui.hud.isHidden()', 'mc.options.hideGui'),
    ('mc.gui.hud.toggle();', 'mc.options.hideGui = !mc.options.hideGui;'),
    ('mc.gameRenderer.mainRenderTarget()', 'mc.getMainRenderTarget()'),
    ('mc.gameRenderer.mainCamera().getFov()', 'mc.options.fov().get()'),
    ('mc.gameRenderer.mainCamera()', 'mc.gameRenderer.getMainCamera()'),
    ('mc.getWindow().handle()', 'mc.getWindow().getWindow()'),
    ('getInventory().getSelectedSlot()', 'getInventory().selected'),
    ('.onPress(new KeyEvent(257, 0, 0))', '.onPress()'),
    ('import net.minecraft.client.input.KeyEvent;\n', ''),
    ('level.getMaxY()', '(level.getMaxBuildHeight() - 1)'),
]
DROP_LINE = [
    re.compile(r'^\s*ClientReceiveMessageEvents\.CHAT\.register\(.*\);\s*$'),
    re.compile(r'^import net\.fabricmc\..*;\s*$'),
]


def port(p):
    s = open(p, encoding='utf-8').read()
    t = s
    for a, b in PLAIN:
        t = t.replace(a, b)
    for a, b in WORD:
        t = re.sub(a, b, t)
    # 1.21.1's screenshots take no scale; a player's teleport no "keep velocity".
    t = re.sub(r'(Screenshot\.grab\([^;]*?), 1, (c -> \{\}\))', r'\1, \2', t)
    t = re.sub(r'(\.teleportTo\([^;]*?), true\);', r'\1);', t)
    lines = [l for l in t.split('\n') if not any(r.match(l) for r in DROP_LINE)]
    t = '\n'.join(lines)
    if t != s:
        open(p, 'w', encoding='utf-8', newline='').write(t)
        return True
    return False


n = 0
for arg in sys.argv[1:]:
    paths = [arg] if os.path.isfile(arg) else [os.path.join(d, f) for d, _, fs in os.walk(arg) for f in fs if f.endswith('.java')]
    for p in paths:
        n += port(p)
print(n, 'files changed')
