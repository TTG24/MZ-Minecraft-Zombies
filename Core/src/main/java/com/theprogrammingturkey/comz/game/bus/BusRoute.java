package com.theprogrammingturkey.comz.game.bus;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * An arena's bus route: the points the bus drives through, in order, round and back to the first; some of them stops,
 * where it waits for players. Saved with the arena (save_data.bus_route), so each match's copy of the arena has it too.
 */
public final class BusRoute
{
	public static final class Node
	{
		public double x, y, z;
		public boolean stop;
		/** A stop's name (shown to riders as it pulls in); empty for "Stop N". */
		public String name;

		public Node(double x, double y, double z, boolean stop, String name)
		{
			this.x = x;
			this.y = y;
			this.z = z;
			this.stop = stop;
			this.name = name == null ? "" : name;
		}
	}

	public final List<Node> nodes = new ArrayList<>();
	/** Seconds the bus waits at each stop before leaving by itself (0: the config's bus.autoDepartSeconds). */
	public int timer;
	/** The arena doors (ids) the countdown waits for: it only runs once one of them is open. None: it always runs. */
	public final List<String> links = new ArrayList<>();

	public boolean usable()
	{
		return nodes.size() >= 3 && stops() > 0;
	}

	public int stops()
	{
		int n = 0;
		for(Node node : nodes)
			if(node.stop)
				n++;
		return n;
	}

	/** Stop i (in route order)'s name. */
	public String stopName(int stop)
	{
		int n = 0;
		for(Node node : nodes)
			if(node.stop && n++ == stop)
				return node.name.isEmpty() ? "Stop " + (stop + 1) : node.name;
		return "Stop " + (stop + 1);
	}

	private BusPath cached;
	private List<double[]> cachedFrom;

	/** The curve through the points (needs at least 3); made again only when they have changed. */
	public BusPath path()
	{
		List<double[]> pts = new ArrayList<>();
		for(Node node : nodes)
			pts.add(new double[]{node.x, node.y, node.z});
		if(cached != null && cachedFrom != null && cachedFrom.size() == pts.size())
		{
			boolean same = true;
			for(int i = 0; i < pts.size() && same; i++)
				same = java.util.Arrays.equals(pts.get(i), cachedFrom.get(i));
			if(same)
				return cached;
		}
		cached = new BusPath(pts);
		cachedFrom = pts;
		return cached;
	}

	/** Which route point each stop is (in route order). */
	public int[] stopNodes()
	{
		int[] out = new int[stops()];
		int n = 0;
		for(int i = 0; i < nodes.size(); i++)
			if(nodes.get(i).stop)
				out[n++] = i;
		return out;
	}

	public JsonObject save()
	{
		JsonObject json = new JsonObject();
		JsonArray arr = new JsonArray();
		for(Node node : nodes)
		{
			JsonObject o = new JsonObject();
			o.addProperty("x", node.x);
			o.addProperty("y", node.y);
			o.addProperty("z", node.z);
			if(node.stop)
				o.addProperty("stop", true);
			if(!node.name.isEmpty())
				o.addProperty("name", node.name);
			arr.add(o);
		}
		json.add("points", arr);
		if(timer > 0)
			json.addProperty("timer", timer);
		if(!links.isEmpty())
		{
			JsonArray l = new JsonArray();
			links.forEach(l::add);
			json.add("doors", l);
		}
		return json;
	}

	public static BusRoute load(JsonObject json)
	{
		BusRoute route = new BusRoute();
		if(json == null || !json.has("points") || !json.get("points").isJsonArray())
			return route;
		if(json.has("timer"))
			route.timer = json.get("timer").getAsInt();
		if(json.has("doors") && json.get("doors").isJsonArray())
			for(JsonElement e : json.getAsJsonArray("doors"))
				route.links.add(e.getAsString());
		for(JsonElement e : json.getAsJsonArray("points"))
		{
			if(!e.isJsonObject())
				continue;
			JsonObject o = e.getAsJsonObject();
			route.nodes.add(new Node(o.get("x").getAsDouble(), o.get("y").getAsDouble(), o.get("z").getAsDouble(),
					o.has("stop") && o.get("stop").getAsBoolean(), o.has("name") ? o.get("name").getAsString() : ""));
		}
		return route;
	}
}
