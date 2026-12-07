package com.theprogrammingturkey.comz.game.bus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.joml.Vector3f;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The bus's make-up, from bus.json (written by tools/vehicle_models/bus.py with its models): the body's parts and where
 * they hang, the wheels, the seats, the doors, and the boxes players stand on and bump into. All in bus space, in blocks:
 * the origin on the ground under the middle of the bus, +z forwards, +y up, +x to the bus's left.
 */
public final class BusShape
{
	public record Part(String model, Vector3f anchor) {}

	public record Wheel(String model, Vector3f at, boolean steer) {}

	public record Seat(Vector3f at, Vector3f facing) {}

	/**
	 * A doorway: where along the bus's right side it is, where riders get off, its doors (two leaves of two panels that
	 * fold inwards: hinged on the line x = hingeX, from the height bottom up, at hingeA and hingeB, the doorway's ends) and
	 * the box that blocks it while they are shut.
	 */
	public record Door(double z0, double z1, Vector3f exit, float hingeX, float bottom, float hingeA, float hingeB, float[] shut)
	{
		/** How long each panel is. */
		public float panelLength()
		{
			return (hingeB - hingeA) / 4;
		}

		/**
		 * Its four panels open by theta (radians, 0 shut): each panel's hinge (x, y, z in bus space), its turn about y and
		 * which way its model reaches (1 along +z: the door model, -1 along -z: the other). The first panel of each leaf
		 * turns in about the doorway's end; the second folds back from the first's far edge, its own far edge running
		 * along the doorway. (As tools/vehicle_models/bus.py's door_poses.)
		 */
		public float[][] panels(double theta)
		{
			float l = panelLength();
			float s = (float) Math.sin(theta), c = (float) Math.cos(theta), th = (float) theta;
			return new float[][]{{hingeX, bottom, hingeA, th, 1}, {hingeX + l * s, bottom, hingeA + l * c, -th, 1},
					{hingeX, bottom, hingeB, -th, -1}, {hingeX + l * s, bottom, hingeB - l * c, th, -1}};
		}
	}

	/** A window zombies break in by: its side (1 left, -1 right), where along it, where a zombie hangs on outside, where it
	 * lands inside, its boards (x, y, z, tilt in degrees about x). */
	public record Window(int side, double z0, double z1, Vector3f latch, Vector3f inside, List<float[]> boards) {}

	private static BusShape shape;

	public final float scale;
	public final List<Part> parts = new ArrayList<>();
	public final List<Wheel> wheels = new ArrayList<>();
	public final float wheelRadius, frontAxle, rearAxle;
	public final List<Seat> seats = new ArrayList<>();
	public final List<Door> doors = new ArrayList<>();
	/** The door panels' models (reaching along +z from the hinge, and along -z), a panel's length in them, the height of
	 * their anchor over a panel's foot, and how far open (degrees) a leaf's first panel turns. */
	public final String doorModel, doorModelBack;
	public final float doorPanel, doorAnchor, doorFold;
	public final List<Window> windows = new ArrayList<>();
	/** The board model; the floor's height; where in the bus a zombie that broke in may walk (x0, z0, x1, z1). */
	public final String boardModel;
	public final float floor;
	public final float[] aisle;
	/** A zombie climbing in at a window: (seconds, blocks out from the side (- inside), the feet's height), as the client's
	 * bus_climb animation was made; bus_tear's length and when in it the plank comes away (seconds). */
	public final float[][] climbIn;
	public final float tearLength, tearFree;
	/** Up onto the roof: the leap's path (as climbIn), the roof's top, and where on it a zombie walks (x0, z0, x1, z1). */
	public final float[][] leap;
	public final float roofTop;
	public final float[] roofArea;
	/** Boxes (x0, y0, z0, x1, y1, z1): solid ones (for the mod: walls, floor, seats), where a player counts as on the bus,
	 * the ladder; and the box the bus runs into things with. */
	public final List<float[]> solid, ride, climb;
	public final float[] hit;

	private BusShape(JsonObject json)
	{
		scale = json.get("scale").getAsFloat();
		for(JsonElement e : json.getAsJsonArray("parts"))
			parts.add(new Part(e.getAsJsonObject().get("model").getAsString(), vec(e.getAsJsonObject().getAsJsonArray("anchor"))));
		for(JsonElement e : json.getAsJsonArray("wheels"))
		{
			JsonObject o = e.getAsJsonObject();
			wheels.add(new Wheel(o.get("model").getAsString(), vec(o.getAsJsonArray("at")), o.get("steer").getAsBoolean()));
		}
		wheelRadius = json.get("wheelRadius").getAsFloat();
		frontAxle = json.get("frontAxle").getAsFloat();
		rearAxle = json.get("rearAxle").getAsFloat();
		for(JsonElement e : json.getAsJsonArray("seats"))
		{
			JsonObject o = e.getAsJsonObject();
			seats.add(new Seat(vec(o.getAsJsonArray("at")), vec(o.getAsJsonArray("facing"))));
		}
		for(JsonElement e : json.getAsJsonArray("doors"))
		{
			JsonObject o = e.getAsJsonObject();
			JsonArray hinges = o.getAsJsonArray("hinges");
			doors.add(new Door(o.get("z0").getAsDouble(), o.get("z1").getAsDouble(), vec(o.getAsJsonArray("exit")),
					o.get("hingeX").getAsFloat(), o.get("bottom").getAsFloat(), hinges.get(0).getAsFloat(), hinges.get(1).getAsFloat(),
					box(o.getAsJsonArray("shut"))));
		}
		JsonObject door = json.getAsJsonObject("door");
		doorModel = door.getAsJsonArray("models").get(0).getAsString();
		doorModelBack = door.getAsJsonArray("models").get(1).getAsString();
		doorPanel = door.get("panel").getAsFloat();
		doorAnchor = door.get("anchor").getAsFloat();
		doorFold = door.get("fold").getAsFloat();
		for(JsonElement e : json.getAsJsonArray("windows"))
		{
			JsonObject o = e.getAsJsonObject();
			List<float[]> boards = new ArrayList<>();
			for(JsonElement b : o.getAsJsonArray("boards"))
			{
				JsonArray a = b.getAsJsonArray();
				boards.add(new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat(), a.get(3).getAsFloat()});
			}
			windows.add(new Window(o.get("side").getAsInt(), o.get("z0").getAsDouble(), o.get("z1").getAsDouble(),
					vec(o.getAsJsonArray("latch")), vec(o.getAsJsonArray("inside")), boards));
		}
		boardModel = json.get("board").getAsString();
		floor = json.get("floor").getAsFloat();
		JsonArray aisleJson = json.getAsJsonArray("aisle");
		climbIn = path(json.getAsJsonArray("climbIn"));
		leap = path(json.getAsJsonArray("leap"));
		JsonObject roof = json.getAsJsonObject("roof");
		roofTop = roof.get("top").getAsFloat();
		roofArea = box4(roof.getAsJsonArray("area"));
		tearLength = json.getAsJsonObject("tear").get("length").getAsFloat();
		tearFree = json.getAsJsonObject("tear").get("free").getAsFloat();
		aisle = new float[]{aisleJson.get(0).getAsFloat(), aisleJson.get(1).getAsFloat(), aisleJson.get(2).getAsFloat(), aisleJson.get(3).getAsFloat()};
		solid = boxes(json.getAsJsonArray("solid"));
		ride = boxes(json.getAsJsonArray("ride"));
		climb = boxes(json.getAsJsonArray("climb"));
		hit = box(json.getAsJsonArray("hit"));
	}

	public static synchronized BusShape get()
	{
		if(shape == null)
		{
			try(InputStream in = BusShape.class.getClassLoader().getResourceAsStream("bus.json"))
			{
				if(in == null)
					throw new IllegalStateException("bus.json is missing from the plugin");
				shape = new BusShape(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
			}
			catch(java.io.IOException e)
			{
				throw new IllegalStateException("Could not read bus.json", e);
			}
		}
		return shape;
	}

	private static Vector3f vec(JsonArray a)
	{
		return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
	}

	private static float[] box(JsonArray a)
	{
		float[] out = new float[6];
		for(int i = 0; i < 6; i++)
			out[i] = a.get(i).getAsFloat();
		return out;
	}

	private static List<float[]> boxes(JsonArray a)
	{
		List<float[]> out = new ArrayList<>();
		for(JsonElement e : a)
			out.add(box(e.getAsJsonArray()));
		return out;
	}

	/** Where a zombie climbing in is, `seconds` into it: {blocks out from the side, height}, eased between the path's points
	 * as zombie_anims.py's keyed() does (smoothstep). */
	public float[] climbAt(double seconds)
	{
		return new float[]{keyed(climbIn, seconds, 1), keyed(climbIn, seconds, 2)};
	}

	/** Where a zombie leaping onto the roof is, `seconds` into it: {blocks out from the side, height}. */
	public float[] leapAt(double seconds)
	{
		return new float[]{keyed(leap, seconds, 1), keyed(leap, seconds, 2)};
	}

	public float leapLength()
	{
		return leap[leap.length - 1][0];
	}

	private static float[][] path(JsonArray json)
	{
		float[][] out = new float[json.size()][];
		for(int i = 0; i < out.length; i++)
		{
			JsonArray a = json.get(i).getAsJsonArray();
			out[i] = new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()};
		}
		return out;
	}

	private static float[] box4(JsonArray a)
	{
		return new float[]{a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat(), a.get(3).getAsFloat()};
	}

	private static float keyed(float[][] k, double s, int ch)
	{
		if(s <= k[0][0])
			return k[0][ch];
		for(int i = 0; i + 1 < k.length; i++)
			if(s <= k[i + 1][0])
			{
				double t = (s - k[i][0]) / (k[i + 1][0] - k[i][0]);
				t = t * t * (3 - 2 * t);
				return (float) (k[i][ch] + (k[i + 1][ch] - k[i][ch]) * t);
			}
		return k[k.length - 1][ch];
	}

	public float climbLength()
	{
		return climbIn[climbIn.length - 1][0];
	}

	/** Whether a bus-space point is in the box, grown by `grow` on every side. */
	public static boolean in(float[] b, double x, double y, double z, double grow)
	{
		return x >= b[0] - grow && x <= b[3] + grow && y >= b[1] - grow && y <= b[4] + grow && z >= b[2] - grow && z <= b[5] + grow;
	}

	/** Whether a player standing at this bus-space point is on the bus (inside it, on its roof, on a step or its ladder). */
	public boolean riding(double x, double y, double z, double grow)
	{
		for(float[] b : ride)
			if(in(b, x, y, z, grow))
				return true;
		return false;
	}
}
