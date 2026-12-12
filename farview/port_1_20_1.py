"""Mechanical edits that turn Sprez's Far View for Minecraft 1.21.1 (branch mc/1.21.1's farview/src)
into the one for 1.20.1 (this branch). Run once to make this branch's sources, which are committed
with the hand edits made after it; to bring a big 1.21.1 change over, copy 1.21.1's farview/src
here and run it again from the repository root:
    git checkout <1.21.1 commit> -- farview/src && git reset -q -- farview/src
    python -I farview/port_1_20_1.py farview/src
then build and fix by hand what it doesn't cover (git diff against the commit before shows those).
What changes, and why:
- 1.20.1 has no CustomPacketPayload or StreamCodec (1.20.5 brought them): the far view's messages
  are its own FarPayloads.Message, each written to and read from a FriendlyByteBuf on a channel of
  its own (FarPayloads.Type, a ResourceLocation), which each loader sends its way.
- ResourceLocation.fromNamespaceAndPath came in 1.21: new ResourceLocation(namespace, path).
- Java 17: no List.getFirst(), Math.clamp or Math.ceilDiv (Minecraft's Mth has both, for ints).
- Blocks renamed since: short grass is grass."""
import os
import re
import sys

root = sys.argv[1]
J = os.path.join(root, 'main', 'java', 'net', 'sprezmods', 'farview')


def rewrite(path, fn):
    s = open(path, encoding='utf-8').read()
    t = fn(s)
    if t != s:
        open(path, 'w', encoding='utf-8', newline='\n').write(t)


def messages(s):
    s = s.replace('import net.minecraft.network.codec.StreamCodec;\n', '')
    s = s.replace('import net.minecraft.network.protocol.common.custom.CustomPacketPayload;\n', '')
    s = re.sub(r'static final StreamCodec<FriendlyByteBuf, (\w+)> CODEC = CustomPacketPayload\.codec\(\w+::write, \w+::new\);',
               r'static final java.util.function.Function<FriendlyByteBuf, \1> READER = \1::new;', s)
    s = re.sub(r'\b(\w+)\.CODEC\b', r'\1.READER', s)
    s = s.replace('StreamCodec<FriendlyByteBuf, T> codec', 'java.util.function.Function<FriendlyByteBuf, T> reader')
    s = s.replace('kind.codec().decode(', 'kind.reader().apply(')
    s = re.sub(r'\n\t\tvoid write\(FriendlyByteBuf b\)', r'\n\t\tpublic void write(FriendlyByteBuf b)', s)
    s = s.replace('new CustomPacketPayload.Type<>(', 'new FarPayloads.Type<>(')
    s = s.replace('CustomPacketPayload.Type', 'FarPayloads.Type')
    s = s.replace('CustomPacketPayload', 'FarPayloads.Message')
    return s


for f in ('FarPayloads.java', 'FarParts.java', 'FarPlatform.java'):
    rewrite(os.path.join(J, f), messages)

# The messages' own kind of message and channel, in FarPayloads.
rewrite(os.path.join(J, 'FarPayloads.java'), lambda s: s.replace('''	/** A kind of message: its type''', '''	/** A message of the far view's: its channel, and itself written to a buffer (read back by its kind's reader). */
	public interface Message {
		Type<?> type();

		void write(FriendlyByteBuf b);
	}

	/** A message's channel. */
	public record Type<T extends Message>(ResourceLocation id) {
	}

	/** A kind of message: its type''', 1).replace('FarPayloads.Message', 'Message').replace('FarPayloads.Type', 'Type'))

# ResourceLocations, and Java 17.
for dirpath, _, files in os.walk(J):
    for f in files:
        if f.endswith('.java'):
            rewrite(os.path.join(dirpath, f), lambda s: s.replace('ResourceLocation.fromNamespaceAndPath(', 'new ResourceLocation(').replace('.getFirst()', '.get(0)')
                    .replace('Math.clamp(', 'net.minecraft.util.Mth.clamp(').replace('Math.ceilDiv(', 'net.minecraft.util.Mth.positiveCeilDiv(').replace('Blocks.SHORT_GRASS', 'Blocks.GRASS'))
