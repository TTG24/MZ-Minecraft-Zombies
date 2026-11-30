package com.theprogrammingturkey.comz.hit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A zombie's Blockbench model (.bbmodel), as far as hitting it goes: its bones and their boxes, and its animations. It
 * reads the files BetterModel draws for players without the client mod, the same ones the mod has (its BbModel), and
 * poses them the same way, so a shot is tested against the zombie as it looks. Pixels, y up, front -z, as in Blockbench.
 */
public final class ModelFile
{
	/** Floats per bone in a pose: rotation, position, scale. */
	public static final int PER_BONE = 9;

	/** What part of the body a box is. */
	public enum Part
	{
		HEAD, BODY, ARM, LEG;

		static Part of(String bone)
		{
			if(bone.equals("hi_head") || bone.equals("jaw"))
				return HEAD;
			if(bone.endsWith("arm") || bone.endsWith("_hand"))
				return ARM;
			if(bone.endsWith("_leg") || bone.endsWith("_shin") || bone.endsWith("_foot") || bone.endsWith("_wound"))
				return LEG;
			return BODY;
		}
	}

	public static final class Bone
	{
		public final String name;
		public final int parent;
		public final float px, py, pz;
		public final Part part;
		/** Its boxes: {x0, y0, z0, x1, y1, z1} in pixels, the see-through ones left out. */
		public final List<float[]> boxes = new ArrayList<>();

		Bone(String name, int parent, float px, float py, float pz)
		{
			this.name = name;
			this.parent = parent;
			this.px = px;
			this.py = py;
			this.pz = pz;
			this.part = Part.of(name);
		}
	}

	private record Track(float[] times, float[][] values, byte[] easing)
	{
		void sample(float t, float[] out, int at)
		{
			int n = times.length;
			if(t <= times[0] || n == 1)
			{
				System.arraycopy(values[0], 0, out, at, 3);
				return;
			}
			if(t >= times[n - 1])
			{
				System.arraycopy(values[n - 1], 0, out, at, 3);
				return;
			}
			int i = Arrays.binarySearch(times, t);
			if(i < 0)
				i = -i - 2;
			i = Math.min(i, n - 2);
			float t0 = times[i], t1 = times[i + 1];
			float f = t1 > t0 ? (t - t0) / (t1 - t0) : 0;
			float[] a = values[i], b = values[i + 1];
			if(easing[i] == 2)
				System.arraycopy(a, 0, out, at, 3);
			else if(easing[i] == 1)
			{
				float[] p = values[Math.max(0, i - 1)], q = values[Math.min(n - 1, i + 2)];
				float f2 = f * f, f3 = f2 * f;
				for(int k = 0; k < 3; k++)
					out[at + k] = 0.5F * (2 * a[k] + (-p[k] + b[k]) * f + (2 * p[k] - 5 * a[k] + 4 * b[k] - q[k]) * f2
							+ (-p[k] + 3 * a[k] - 3 * b[k] + q[k]) * f3);
			}
			else
				for(int k = 0; k < 3; k++)
					out[at + k] = a[k] + (b[k] - a[k]) * f;
		}
	}

	public static final class Animation
	{
		public final float length;
		private final boolean loops;
		/** [bone][rotation, position, scale], null where the animation doesn't key it. */
		private final Track[][] tracks;

		private Animation(float length, boolean loops, int bones)
		{
			this.length = length;
			this.loops = loops;
			this.tracks = new Track[bones][3];
		}

		public boolean keys(int bone)
		{
			return tracks[bone][0] != null || tracks[bone][1] != null || tracks[bone][2] != null;
		}

		/** The bone's pose at time t (seconds) into out[at..at+9); channels it doesn't key stay at rest. */
		public void sample(int bone, float t, float[] out, int at)
		{
			if(loops && length > 0)
			{
				t %= length;
				if(t < 0)
					t += length;
			}
			for(int c = 0; c < 3; c++)
			{
				if(tracks[bone][c] != null)
					tracks[bone][c].sample(t, out, at + c * 3);
				else
					Arrays.fill(out, at + c * 3, at + c * 3 + 3, c == 2 ? 1 : 0);
			}
		}
	}

	public final List<Bone> bones = new ArrayList<>();
	public final Map<String, Integer> boneIndex = new HashMap<>();
	public final Map<String, Animation> animations = new HashMap<>();

	private ModelFile()
	{
	}

	public static ModelFile read(Reader reader) throws IOException
	{
		JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
		ModelFile model = new ModelFile();
		List<BufferedImage> textures = new ArrayList<>();
		List<Float> uvWidths = new ArrayList<>();
		for(JsonElement e : json.getAsJsonArray("textures"))
		{
			JsonObject t = e.getAsJsonObject();
			BufferedImage image = null;
			if(t.has("source"))
			{
				String source = t.get("source").getAsString();
				image = ImageIO.read(new ByteArrayInputStream(Base64.getDecoder().decode(source.substring(source.indexOf(',') + 1))));
			}
			textures.add(image);
			uvWidths.add(t.has("uv_width") ? t.get("uv_width").getAsFloat() : 64);
		}
		Map<String, JsonObject> elements = new HashMap<>();
		for(JsonElement e : json.getAsJsonArray("elements"))
			elements.put(e.getAsJsonObject().get("uuid").getAsString(), e.getAsJsonObject());
		Map<String, JsonObject> groups = new HashMap<>();
		for(JsonElement g : json.getAsJsonArray("groups"))
			groups.put(g.getAsJsonObject().get("uuid").getAsString(), g.getAsJsonObject());
		Map<String, Integer> byUuid = new HashMap<>();
		for(JsonElement node : json.getAsJsonArray("outliner"))
			model.addBone(node.getAsJsonObject(), -1, groups, elements, byUuid, textures, uvWidths);
		for(JsonElement a : json.getAsJsonArray("animations"))
			model.readAnimation(a.getAsJsonObject(), byUuid);
		return model;
	}

	private void addBone(JsonObject node, int parent, Map<String, JsonObject> groups, Map<String, JsonObject> elements,
	                     Map<String, Integer> byUuid, List<BufferedImage> textures, List<Float> uvWidths)
	{
		String uuid = node.get("uuid").getAsString();
		JsonObject g = groups.get(uuid);
		JsonArray origin = g.getAsJsonArray("origin");
		Bone bone = new Bone(g.get("name").getAsString(), parent, origin.get(0).getAsFloat(), origin.get(1).getAsFloat(),
				origin.get(2).getAsFloat());
		int index = bones.size();
		bones.add(bone);
		boneIndex.put(bone.name, index);
		byUuid.put(uuid, index);
		for(JsonElement child : node.getAsJsonArray("children"))
		{
			if(!child.isJsonPrimitive())
			{
				addBone(child.getAsJsonObject(), index, groups, elements, byUuid, textures, uvWidths);
				continue;
			}
			JsonObject e = elements.get(child.getAsString());
			// (glowing boxes are the eyes, flat on the face; a box with nothing painted on it is not there to hit)
			if(e == null || e.has("light_emission") && e.get("light_emission").getAsInt() > 0 || !painted(e, textures, uvWidths))
				continue;
			float inflate = e.has("inflate") ? e.get("inflate").getAsFloat() : 0;
			JsonArray from = e.getAsJsonArray("from"), to = e.getAsJsonArray("to");
			bone.boxes.add(new float[] {from.get(0).getAsFloat() - inflate, from.get(1).getAsFloat() - inflate,
					from.get(2).getAsFloat() - inflate, to.get(0).getAsFloat() + inflate, to.get(1).getAsFloat() + inflate,
					to.get(2).getAsFloat() + inflate});
		}
	}

	/** Does any face of this box have a pixel that shows (an overlay layer left blank on this skin does not)? */
	private static boolean painted(JsonObject element, List<BufferedImage> textures, List<Float> uvWidths)
	{
		JsonObject faces = element.getAsJsonObject("faces");
		for(Map.Entry<String, JsonElement> entry : faces.entrySet())
		{
			JsonObject f = entry.getValue().getAsJsonObject();
			if(!f.has("texture") || f.get("texture").isJsonNull())
				continue;
			int index = f.get("texture").getAsInt();
			BufferedImage image = index < textures.size() ? textures.get(index) : null;
			if(image == null)
				return true; // no picture to tell by: it counts
			float k = image.getWidth() / uvWidths.get(index);
			JsonArray uv = f.getAsJsonArray("uv");
			float u0 = uv.get(0).getAsFloat() * k, v0 = uv.get(1).getAsFloat() * k;
			float u1 = uv.get(2).getAsFloat() * k, v1 = uv.get(3).getAsFloat() * k;
			for(int y = (int) Math.min(v0, v1); y < Math.ceil(Math.max(v0, v1)); y++)
				for(int x = (int) Math.min(u0, u1); x < Math.ceil(Math.max(u0, u1)); x++)
					if(x >= 0 && y >= 0 && x < image.getWidth() && y < image.getHeight() && (image.getRGB(x, y) >>> 24) >= 25)
						return true;
		}
		return false;
	}

	private void readAnimation(JsonObject a, Map<String, Integer> byUuid)
	{
		Animation anim = new Animation(a.get("length").getAsFloat(), a.get("loop").getAsString().equals("loop"), bones.size());
		for(Map.Entry<String, JsonElement> entry : a.getAsJsonObject("animators").entrySet())
		{
			Integer bone = byUuid.get(entry.getKey());
			if(bone == null)
				continue;
			Map<Integer, List<JsonObject>> byChannel = new HashMap<>();
			for(JsonElement k : entry.getValue().getAsJsonObject().getAsJsonArray("keyframes"))
			{
				JsonObject key = k.getAsJsonObject();
				int channel = switch(key.get("channel").getAsString())
				{
					case "rotation" -> 0;
					case "position" -> 1;
					case "scale" -> 2;
					default -> -1;
				};
				if(channel >= 0)
					byChannel.computeIfAbsent(channel, c -> new ArrayList<>()).add(key);
			}
			for(Map.Entry<Integer, List<JsonObject>> c : byChannel.entrySet())
			{
				List<JsonObject> keys = c.getValue();
				keys.sort((x, y) -> Float.compare(x.get("time").getAsFloat(), y.get("time").getAsFloat()));
				int n = keys.size();
				float[] times = new float[n];
				float[][] values = new float[n][3];
				byte[] easing = new byte[n];
				for(int i = 0; i < n; i++)
				{
					JsonObject key = keys.get(i);
					times[i] = key.get("time").getAsFloat();
					JsonObject p = key.getAsJsonArray("data_points").get(0).getAsJsonObject();
					values[i][0] = p.get("x").getAsFloat();
					values[i][1] = p.get("y").getAsFloat();
					values[i][2] = p.get("z").getAsFloat();
					if(c.getKey() == 0)
					{
						// stored the way BetterModel wants them (X and Y turned the other way): back to Blockbench's angles
						values[i][0] = -values[i][0];
						values[i][1] = -values[i][1];
					}
					String ease = key.has("interpolation") ? key.get("interpolation").getAsString() : "linear";
					easing[i] = (byte) (ease.equals("catmullrom") ? 1 : ease.equals("step") ? 2 : 0);
				}
				anim.tracks[bone][c.getKey()] = new Track(times, values, easing);
			}
		}
		animations.put(a.get("name").getAsString(), anim);
	}

	/** A pose with every bone at rest. */
	public float[] restPose()
	{
		float[] pose = new float[bones.size() * PER_BONE];
		for(int b = 0; b < bones.size(); b++)
			Arrays.fill(pose, b * PER_BONE + 6, b * PER_BONE + 9, 1);
		return pose;
	}

	/** Each bone's matrix (pixels, model space): parent * T(pivot + offset) * Rz * Ry * Rx * S * T(-pivot). */
	public Matrix4f[] matrices(float[] pose)
	{
		Matrix4f[] out = new Matrix4f[bones.size()];
		for(int i = 0; i < out.length; i++)
		{
			Bone b = bones.get(i);
			int o = i * PER_BONE;
			Matrix4f local = new Matrix4f()
					.translate(b.px + pose[o + 3], b.py + pose[o + 4], b.pz + pose[o + 5])
					.rotateZ((float) Math.toRadians(pose[o + 2]))
					.rotateY((float) Math.toRadians(pose[o + 1]))
					.rotateX((float) Math.toRadians(pose[o]))
					.scale(pose[o + 6], pose[o + 7], pose[o + 8])
					.translate(-b.px, -b.py, -b.pz);
			out[i] = b.parent >= 0 ? new Matrix4f(out[b.parent]).mul(local) : local;
		}
		return out;
	}

	/** Where a ray first meets the posed model: how far along it, and the part. */
	public record Meet(double distance, Part part)
	{
	}

	/**
	 * Where the ray (blocks, world space; {@code dir} a unit vector) first meets the model posed by {@code pose}, standing
	 * at (x, y, z), turned to {@code bodyYaw} and drawn {@code size} times as big; null if it misses or only meets it
	 * beyond {@code max}.
	 */
	public Meet hit(float[] pose, double x, double y, double z, float bodyYaw, double size, double[] origin, double[] dir, double max)
	{
		Matrix4f[] matrices = matrices(pose);
		// into the model's own space: relative to its feet (kept small, for float precision), turned back, in pixels
		Matrix4f toModel = new Matrix4f().rotationY((float) Math.toRadians(180.0F - bodyYaw)).scale((float) (size / 16.0)).invert();
		Vector3f from = new Vector3f((float) (origin[0] - x), (float) (origin[1] - y), (float) (origin[2] - z));
		toModel.transformPosition(from);
		Vector3f along = toModel.transformDirection(new Vector3f((float) dir[0], (float) dir[1], (float) dir[2]));

		double best = max;
		Part part = null;
		Vector3f o = new Vector3f(), d = new Vector3f();
		Matrix4f inverse = new Matrix4f();
		for(int i = 0; i < matrices.length; i++)
		{
			Bone bone = bones.get(i);
			if(bone.boxes.isEmpty() || Math.abs(matrices[i].determinant3x3()) < 1.0E-6F)
				continue; // scaled to nothing (a blown-off leg)
			matrices[i].invert(inverse);
			inverse.transformPosition(from, o);
			inverse.transformDirection(along, d);
			for(float[] box : bone.boxes)
			{
				// (the distance along the ray is the same in every space, as the direction is carried through unchanged)
				double t = enter(o, d, box);
				if(t >= 0 && t < best)
				{
					best = t;
					part = bone.part;
				}
			}
		}
		return part == null ? null : new Meet(best, part);
	}

	/** Where along the ray it enters the box (0 if it starts inside); -1 if it misses. */
	private static double enter(Vector3f o, Vector3f d, float[] box)
	{
		double near = 0, far = Double.MAX_VALUE;
		for(int i = 0; i < 3; i++)
		{
			float start = o.get(i), step = d.get(i);
			if(Math.abs(step) < 1.0E-9F)
			{
				if(start < box[i] || start > box[i + 3])
					return -1;
				continue;
			}
			double a = (box[i] - start) / step, b = (box[i + 3] - start) / step;
			near = Math.max(near, Math.min(a, b));
			far = Math.min(far, Math.max(a, b));
			if(near > far)
				return -1;
		}
		return near;
	}

	/**
	 * How far (blocks) the point, given from the zombie's feet, is from its head as posed (0 on or inside it); a large
	 * number if it has no head showing.
	 */
	public double headGap(float[] pose, float bodyYaw, double size, double x, double y, double z)
	{
		Matrix4f[] matrices = matrices(pose);
		Matrix4f world = new Matrix4f().rotationY((float) Math.toRadians(180.0F - bodyYaw)).scale((float) (size / 16.0));
		Matrix4f m = new Matrix4f(), inverse = new Matrix4f();
		Vector3f target = new Vector3f((float) x, (float) y, (float) z), p = new Vector3f();
		double best = Double.MAX_VALUE;
		for(int i = 0; i < matrices.length; i++)
		{
			Bone bone = bones.get(i);
			if(bone.part != Part.HEAD || Math.abs(matrices[i].determinant3x3()) < 1.0E-6F)
				continue;
			world.mul(matrices[i], m);
			m.invert(inverse);
			for(float[] box : bone.boxes)
			{
				inverse.transformPosition(target, p);
				p.set(Math.max(box[0], Math.min(box[3], p.x)), Math.max(box[1], Math.min(box[4], p.y)), Math.max(box[2], Math.min(box[5], p.z)));
				best = Math.min(best, m.transformPosition(p).distance(target));
			}
		}
		return best;
	}
}
