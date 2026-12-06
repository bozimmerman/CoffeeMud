package com.planet_ink.coffee_mud.Locales;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.interfaces.ItemPossessor.Expire;
import com.planet_ink.coffee_mud.core.interfaces.ItemPossessor.Move;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import java.util.*;
/*
   Copyright 2026-2026 Bo Zimmerman

   Licensed under the Apache License, Version 2.0 (the "License");
   you may not use this file except in compliance with the License.
   You may obtain a copy of the License at

	   http://www.apache.org/licenses/LICENSE-2.0

   Unless required by applicable law or agreed to in writing, software
   distributed under the License is distributed on an "AS IS" BASIS,
   WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
   See the License for the specific language governing permissions and
   limitations under the License.
*/

public class ForeignRoom extends ThinRoom implements ForeignObject, ForeignLocale
{
	protected volatile String	targetHost	= "";
	protected volatile int		targetPort	= 0;
	
	protected static final Map<String,Long> handed = new HashMap<String,Long>();
	protected static final long ACK_MS = 10000;
	protected static final Map<String,HandOver> handOvers = new LinkedHashMap<String,HandOver>();
	protected static final Map<String,List<HandOver>> handQueues = new HashMap<String,List<HandOver>>();
	protected static final IdentityHashMap<Environmental,String> foreignNames = new IdentityHashMap<Environmental,String>();

	@Override
	public String ID()
	{
		return "ForeignRoom";
	}

	@Override
	public String Name()
	{
		if(targetHost.length()==0)
			return "";
		return targetHost + ":" + targetPort;
	}

	@Override
	public String displayText()
	{
		return Name();
	}

	@Override
	public void send(final MOB source, final CMMsg msg)
	{
		if(msg == null)
			return;
		final List<Runnable> trails = msg.trailerRunnables();
		if((trails != null) && (trails.size() > 0))
		{
			for(final Runnable r : trails)
				CMLib.threads().executeRunnable(r);
		}
	}

	protected boolean requestTransfer(final MOB mob)
	{
		if(!canTransfer(mob))
			return false;
		if(!mob.isPlayer())
			return requestForeignTransfer(mob, new HashSet<MOB>());
		final Session S = mob.session();
		if(S == null)
			return false;
		S.doPing(Session.SessionPing.PLAYERTRANSFER,
				new Pair<String,Integer>(targetHost, Integer.valueOf(targetPort)));
		return true;
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		if((msg.sourceMinor()==CMMsg.TYP_ENTER)
		&&(msg.target()==this)
		&&(msg.source() instanceof MOB))
		{
			final MOB mob = (MOB)msg.source();
			Log.debugOut("MPCP/Foreign", "ok "+mob.Name()+" can="+canTransfer(mob)+" player="+mob.isPlayer());
			if(!canTransfer(mob))
				return false;
			if(mob.isPlayer())
				msg.addTrailerRunnable(new PlayerTransfer(mob, this, mob.location(), targetHost, targetPort));
		}
		return super.okMessage(myHost, msg);
	}

	protected static class PlayerTransfer implements Runnable
	{
		protected static final long	RETRY_MS	= 250;
		protected static final long	GIVE_UP_MS	= 30000;

		protected final MOB			mob;
		protected final Room		room;
		protected final Room		home;
		protected final String		host;
		protected final int			port;
		protected final long		deadline;
		protected boolean			launched	= false;

		protected PlayerTransfer(final MOB mob, final Room room, final Room home, final String host, final int port)
		{
			this.mob = mob;
			this.room = room;
			this.home = home;
			this.host = host;
			this.port = port;
			this.deadline = System.currentTimeMillis() + GIVE_UP_MS;
		}

		protected boolean moveIsOver()
		{
			if(!here(mob.location()))
			{
				Log.debugOut("MPCP/Foreign", "move not over: '" + mob.Name() + "' is at " + roomIDOf(mob.location())
						+ " not " + roomIDOf(room));
				return false;
			}
			return packIsHere(mob, new HashSet<MOB>()) && (!handsPending(host, port));
		}

		protected String roomIDOf(final Room R)
		{
			return (R == null) ? "null" : R.roomID();
		}

		protected boolean packIsHere(final MOB leader, final Set<MOB> seen)
		{
			if(!seen.add(leader))
				return true;
			final Rideable riding = leader.riding();
			if((riding instanceof Environmental) && (!here(CMLib.map().roomLocation((Environmental)riding))))
			{
				Log.debugOut("MPCP/Foreign", "pack not here: '" + leader.Name() + "' rides '" + ((Environmental)riding).Name()
						+ "' at " + roomIDOf(CMLib.map().roomLocation((Environmental)riding))
						+ " destroyed=" + ((Environmental)riding).amDestroyed());
				return false;
			}
			for(final Enumeration<Pair<MOB,Short>> f = leader.followers(); f.hasMoreElements(); )
			{
				final MOB fol = f.nextElement().first;
				if(fol == null)
					continue;
				if(!here(CMLib.map().roomLocation(fol)))
				{
					Log.debugOut("MPCP/Foreign", "pack not here: follower '" + fol.Name() + "' of '" + leader.Name()
							+ "' follows=" + ((fol.amFollowing() == null) ? "null" : fol.amFollowing().Name())
							+ " listed=" + leader.isFollowedBy(fol)
							+ " at " + roomIDOf(CMLib.map().roomLocation(fol))
							+ " destroyed=" + fol.amDestroyed());
					return false;
				}
				if(!packIsHere(fol, seen))
					return false;
			}
			return true;
		}

		protected boolean here(final Room R)
		{
			if((R == null) || (room == null))
				return false;
			if(R == room)
				return true;
			return R.roomID().equals(room.roomID());
		}

		@Override
		public void run()
		{
			if(launched)
				return;
			final Session S = mob.session();
			if((S == null) || (!CMLib.flags().isInTheGame(mob, false)))
			{
				Log.debugOut("MPCP/Foreign", "run " + System.identityHashCode(this) + " skipped " + mob.Name()
						+ " sess=" + (((S == null) ? "null" : "yes"))
						+ " inGame=" + CMLib.flags().isInTheGame(mob,false));
				return;
			}
			final boolean over = moveIsOver();
			Log.debugOut("MPCP/Foreign", "run " + System.identityHashCode(this) + " " + mob.Name() + " over=" + over
					+ " left=" + (deadline - System.currentTimeMillis())
					+ " loc=" + roomIDOf(mob.location())
					+ " followers=" + mob.numFollowers());
			if((!over) && (System.currentTimeMillis() < deadline))
			{
				CMLib.threads().scheduleRunnable(this, RETRY_MS);
				return;
			}
			launched = true;
			Log.debugOut("MPCP/Foreign", "launching " + System.identityHashCode(this) + " " + mob.Name() + " over=" + over);
			if(room instanceof ForeignRoom)
			{
				final Set<MOB> sent = new HashSet<MOB>();
				sent.add(mob);
				final List<MOB> pack = new ArrayList<MOB>(mob.numFollowers());
				for(final Enumeration<Pair<MOB,Short>> f = mob.followers(); f.hasMoreElements(); )
				{
					final MOB fol = f.nextElement().first;
					if((fol != null) && (fol != mob) && (!fol.isPlayer()) && (!fol.amDestroyed()))
						pack.add(fol);
				}
				for(final MOB fol : pack)
					((ForeignRoom)room).requestForeignTransfer(fol, sent);
				Log.debugOut("MPCP/Foreign", "pack sent " + System.identityHashCode(this) + " " + mob.Name() + " count=" + pack.size());
			}
			try
			{
				Log.debugOut("MPCP/Foreign", "ping mpcp="+S.getClientTelnetMode(Session.TELNET_MPCP)+" -> "+host+":"+port);
				S.doPing(Session.SessionPing.PLAYERTRANSFER, new Pair<String,Integer>(host, Integer.valueOf(port)));
				Log.debugOut("MPCP/Foreign", "ping done " + System.identityHashCode(this) + " " + mob.Name());
			}
			catch(final Exception e)
			{
				Log.errOut("MPCP/Foreign", e);
			}
			if((home != null) && (here(mob.location())) && (mob.location() != home))
				home.bringMobHere(mob, false);

		}
	}

	protected boolean canTransfer(final MOB mob)
	{
		if(mob == null)
			return false;
		if((targetHost.length()==0) || (targetPort <= 0))
		{
			Log.errOut("ForeignRoom", "Room '" + roomID() + "' has no target mud configured.");
			return false;
		}
		if(!mob.isPlayer())
			return true;
		final Session S = mob.session();
		if((S == null) || (!S.getClientTelnetMode(Session.TELNET_MPCP)))
		{
			S.println(L("You feel " + Name() + " resist you; you must be connected through the proxy to pass."));
			return false;
		}
		return true;
	}

	protected String transferID(final Environmental E)
	{
		return transferID(E, targetHost, targetPort);
	}

	protected static class HandOver
	{
		protected final Environmental	E;
		protected final String			host;
		protected final int				port;
		protected final String			seq;
		protected final MOB				carrier;
		protected final MiniJSON.JSONObject	doc;
		protected volatile boolean		acked	= false;
		protected volatile String		name	= null;

		protected HandOver(final Environmental E, final String host, final int port, final String seq,
				final MOB carrier, final MiniJSON.JSONObject doc)
		{
			this.E=E;
			this.host=host;
			this.port=port;
			this.seq=seq;
			this.carrier=carrier;
			this.doc=doc;
		}
	}

	protected static String handKeyOf(final String host, final int port)
	{
		return host.toLowerCase() + ":" + port;
	}

	protected static boolean handsPending(final String host, final int port)
	{
		synchronized(handQueues)
		{
			final List<HandOver> q = handQueues.get(handKeyOf(host, port));
			return (q != null) && (!q.isEmpty());
		}
	}

	protected static void handItOver(final Environmental E, final String host, final int port, final String seq,
			final MOB carrier, final MiniJSON.JSONObject doc)
	{
		final HandOver H = new HandOver(E, host, port, seq, carrier, doc);
		final String key = handKeyOf(host, port);
		boolean first = false;
		synchronized(handQueues)
		{
			handOvers.put(seq, H);
			List<HandOver> q = handQueues.get(key);
			if(q == null)
			{
				q = new ArrayList<HandOver>();
				handQueues.put(key, q);
				first = true;
			}
			q.add(H);
		}
		if(first)
			CMLib.threads().scheduleRunnable(new Runnable()
			{
				@Override
				public void run()
				{
					handOverQueue(host, port);
				}
			}, 10);
	}

	protected static void handOverQueue(final String host, final int port)
	{
		final String key = handKeyOf(host, port);
		while(true)
		{
			final HandOver H;
			synchronized(handQueues)
			{
				final List<HandOver> q = handQueues.get(key);
				if((q == null) || (q.isEmpty()))
				{
					handQueues.remove(key);
					return;
				}
				H = q.get(0);
			}
			final Environmental ship = boardableOf(H.E);
			if(ship != null)
				H.doc.put("foreign_aboard", idFor(ship));
			if(CMLib.protocol().sendMPCPTransfer(H.carrier, H.host, H.port, H.doc.toString()))
			{
				final long deadline = System.currentTimeMillis() + ACK_MS;
				while((!H.acked) && (System.currentTimeMillis() < deadline))
				{
					try
					{
						Thread.sleep(50);
					}
					catch(final InterruptedException e)
					{
						break;
					}
				}
				if(H.acked)
				{
					Log.debugOut("MPCP/Foreign", "confirmed '" + H.E.name() + "' as '" + H.name + "'");
					if(H.name != null)
						synchronized(foreignNames)
						{
							foreignNames.put(H.E, H.name);
						}
					if((H.E instanceof MOB) && (!((MOB)H.E).isPlayer()))
						handedOver((MOB)H.E);
					else
					if(H.E instanceof Item)
						handedOver((Item)H.E);
				}
				else
					Log.errOut("MPCP/Foreign", "'" + H.E.name() + "' was not confirmed by " + key + "; leaving it here.");
			}
			else
				Log.errOut("ForeignRoom", "'" + H.E.name() + "' could not leave " + key + "; no session to the proxy is available.");
			synchronized(handQueues)
			{
				handOvers.remove(H.seq);
				final List<HandOver> q = handQueues.get(key);
				if(q != null)
					q.remove(H);
			}
		}
	}

	public void receivedAck(final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException
	{
		final String seq = doc.containsKey("foreign_ack") ? doc.getCheckedString("foreign_ack") : "";
		if(seq.length() == 0)
			return;
		final HandOver H;
		synchronized(handQueues)
		{
			H = handOvers.get(seq);
		}
		if(H != null)
		{
			H.name = doc.containsKey("foreign_name") ? doc.getCheckedString("foreign_name") : null;
			H.acked = true;
		}
	}

	protected static String idFor(final Environmental E)
	{
		synchronized(foreignNames)
		{
			final String known = foreignNames.get(E);
			if((known != null) && (known.length() > 0))
				return known;
		}
		return transferIDOf(E);
	}

	protected static String transferIDOf(final Environmental E)
	{
		if(E == null)
			return "";
		final String known = findID(E);
		if(known.length() > 0)
			return known;
		final String id = "f" + UUID.randomUUID().toString();
		final Link L = linkOf("", 0, id, E.Name(), E instanceof Rideable);
		if(L != null)
			L.real = E;
		return id;
	}

	protected boolean requestForeignTransfer(final Environmental E, final Set<MOB> sent)
	{
		return requestForeignTransfer(E, sent, null);
	}

	protected boolean requestForeignTransfer(final Environmental E, final Set<MOB> sent, final MOB carrierHint)
	{
		if((E == null) || (targetHost.length()==0) || (targetPort <= 0))
			return false;
		final String handKey = (transferID(E).toLowerCase() + "|" + targetHost + ":" + targetPort + "|" + roomID());
		synchronized(handed)
		{
			final Long lastHand = handed.get(handKey);
			if((lastHand != null) && ((System.currentTimeMillis() - lastHand.longValue()) < 3000))
				return true;
			handed.put(handKey, Long.valueOf(System.currentTimeMillis()));
		}
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		final String seq = "f" + UUID.randomUUID().toString();
		doc.put("foreign_seq", seq);
		if(E instanceof MOB)
		{
			final MOB mob = (MOB)E;
			doc.put("foreign_mob", mob.name());
			doc.put("foreign_class", CMClass.classID(mob));
			doc.put("foreign_id", transferID(mob));
			doc.put("foreign_dbid", dbID(mob));
			doc.put("foreign_text", mob.text());
			doc.put("foreign_level", Long.valueOf(mob.phyStats().level()));
			if(mob instanceof Followable)
			{
				final Followable<?> leader = ((Followable<?>)mob).amFollowing();
				if(leader instanceof Environmental)
				{
					doc.put("foreign_follow", ((Environmental)leader).Name());
					doc.put("foreign_follow_id", idFor((Environmental)leader));
				}
			}
		}
		else
		if(E instanceof Item)
		{
			final Item item = (Item)E;
			doc.put("foreign_item", item.name());
			doc.put("foreign_id", transferID(item));
			doc.put("foreign_dbid", dbID(item));
			doc.put("foreign_class", CMClass.classID(item));
			doc.put("foreign_text", item.text());
		}
		else
			return false;
		if(E instanceof Rider)
		{
			final Rideable leader = ((Rider)E).riding();
			if(leader instanceof Environmental)
			{
				doc.put("foreign_ridden", ((Environmental)leader).Name());
				doc.put("foreign_ridden_id", idFor((Environmental)leader));
			}
		}
		doc.put("foreign_room", roomID());
		Environmental subject = E;
		for(int o=0;(o<64)&&(subject instanceof Item);o++)
			subject = ((Item)subject).owner();
		MOB carrier = (subject instanceof MOB) ? (MOB)subject : null;
		if((carrier == null) && (E instanceof Rideable))
		{
			final Rideable mounted = (Rideable)E;
			for(int r=0;r<mounted.numRiders();r++)
			{
				final Rider rider = mounted.fetchRider(r);
				if((rider instanceof MOB)
				&&(((MOB)rider).session() != null)
				&&((MOB)rider).session().getClientTelnetMode(Session.TELNET_MPCP))
				{
					carrier = (MOB)rider;
					break;
				}
			}
		}
		if((carrier == null) && (E instanceof Rider) && (((Rider)E).riding() instanceof MOB))
		{
			MOB mounted = (MOB)((Rider)E).riding();
			for(int c=0;(mounted != null) && (c<64);c++)
			{
				if((mounted.session() != null) && mounted.session().getClientTelnetMode(Session.TELNET_MPCP))
				{
					carrier = mounted;
					break;
				}
				final Object up = (mounted instanceof Followable) ? ((Followable<?>)mounted).amFollowing() : null;
				mounted = (up instanceof MOB) ? (MOB)up : null;
			}
		}
		if((carrier == null)
		&&(carrierHint != null)
		&&(carrierHint.session() != null)
		&&(carrierHint.session().getClientTelnetMode(Session.TELNET_MPCP)))
			carrier = carrierHint;
		if((carrier == null) && (E instanceof Rider) && (((Rider)E).riding() instanceof Environmental))
		{
			final Environmental mount = (Environmental)((Rider)E).riding();
			final Link L = linkOf(targetHost, targetPort, transferID(mount), mount.Name(), (mount instanceof Rideable));
			if(L != null)
			{
				final Environmental sentBy = (L.rider != null) ? L.rider : L.carrier;
				if((sentBy instanceof MOB)
				&&(((MOB)sentBy).session() != null)
				&&((MOB)sentBy).session().getClientTelnetMode(Session.TELNET_MPCP))
					carrier = (MOB)sentBy;
			}
		}
		for(int s=0;(carrier != null)&&(s<64);s++)
		{
			if((carrier.session() != null) && (carrier.session().getClientTelnetMode(Session.TELNET_MPCP)))
				break;
			final Object follower = (carrier instanceof Followable) ? ((Followable<?>)carrier).amFollowing() : null;
			final MOB leader = (follower instanceof MOB) ? (MOB)follower : null;
			if((leader != null) && (leader != carrier))
			{
				carrier = leader;
				continue;
			}
			MOB riderCarrier = null;
			final Rideable beingRidden = carrier.riding();
			if(beingRidden != null)
			{
				for(int r=0;r<beingRidden.numRiders();r++)
				{
					final Rider rider = beingRidden.fetchRider(r);
					if((rider instanceof MOB)
					&&(((MOB)rider).session() != null)
					&&((MOB)rider).session().getClientTelnetMode(Session.TELNET_MPCP))
					{
						riderCarrier = (MOB)rider;
						break;
					}
				}
			}
			if((riderCarrier == null) && (carrier instanceof Rideable))
			{
				final Rideable riddenCarrier = (Rideable)carrier;
				for(int r=0;r<riddenCarrier.numRiders();r++)
				{
					final Rider rider = riddenCarrier.fetchRider(r);
					if((rider instanceof MOB)
					&&(((MOB)rider).session() != null)
					&&((MOB)rider).session().getClientTelnetMode(Session.TELNET_MPCP))
					{
						riderCarrier = (MOB)rider;
						break;
					}
				}
			}
			carrier = riderCarrier;
			break;
		}
		if(carrier == null)
			carrier = carrierFor(E, carrierHint);
		try
		{
			Log.debugOut("MPCP/Foreign", "handing over " + CMClass.classID(E) + " '" + E.Name() + "'" 
						+ " follow=" + (doc.containsKey("foreign_follow")?doc.getCheckedString("foreign_follow"):"") 
						+ " ridden=" + (doc.containsKey("foreign_ridden")?doc.getCheckedString("foreign_ridden"):"") 
						+ " id=" + (doc.containsKey("foreign_id")?doc.getCheckedString("foreign_id"):"") 
						+ " room=" + roomID() + " carrier=" + ((carrier==null)?"nobody":carrier.Name()) 
						+ " to " + targetHost + ":" + targetPort);
		}
		catch(final MiniJSON.MJSONException e)
		{
			Log.errOut("MPCP/Foreign", e);
		}

		if(E instanceof Rideable)
		{
			final Link L = linkOf(targetHost, targetPort, transferID(E), E.Name(), true);
			if((L != null) && (carrier != null) && (((Rider)carrier).riding() == E))
				L.rider = carrier;
		}
		if(carrier != null)
		{
			final Link L = linkOf(targetHost, targetPort, transferID(E), E.Name(), (E instanceof Rideable));
			if(L != null)
				L.carrier = carrier;
		}
		handItOver(E, targetHost, targetPort, seq, carrier, doc);
		if((E instanceof MOB) && (!sent.add((MOB)E)))
			return true;
		if(E instanceof Rider)
		{
			final Rideable ridden = ((Rider)E).riding();
			if((ridden instanceof Environmental)
			&&(!(ridden instanceof MOB) || (!((MOB)ridden).isPlayer())))
				requestForeignTransfer((Environmental)ridden, sent);
		}
		if(E instanceof MOB)
		{
			final MOB mob = (MOB)E;
			final List<MOB> pack = new ArrayList<MOB>(mob.numFollowers());
			for(final Enumeration<Pair<MOB,Short>> f = mob.followers(); f.hasMoreElements(); )
			{
				final MOB fol = f.nextElement().first;
				if((fol != null) && (!fol.isPlayer()) && (!fol.amDestroyed()))
					pack.add(fol);
			}
			for(final MOB fol : pack)
				requestForeignTransfer(fol, sent);
		}
		if(E instanceof Boardable)
		{
			final List<MOB> aboard = new ArrayList<MOB>();
			final Area interior = ((Boardable)E).getArea();
			if(interior != null)
			{
				for(final Enumeration<Room> r = interior.getCompleteMap(); r.hasMoreElements(); )
				{
					final Room I = r.nextElement();
					if(I == null)
						continue;
					for(final Enumeration<MOB> m = I.inhabitants(); m.hasMoreElements(); )
					{
						final MOB M = m.nextElement();
						if((M != null) && (!M.amDestroyed()))
							aboard.add(M);
					}
				}
			}
			for(final MOB M : aboard)
			{
				if(!M.isPlayer())
					requestForeignTransfer(M, sent, carrier);
			}
			for(final MOB M : aboard)
			{
				if(M.isPlayer())
					sendPlayerLater(M);
			}
		}
		if(E instanceof Rideable)
		{
			final Rideable ridden = (Rideable)E;
			final List<Rider> riders = new ArrayList<Rider>(ridden.numRiders());
			for(int r=0;r<ridden.numRiders();r++)
			{
				final Rider rider = ridden.fetchRider(r);
				if((rider instanceof MOB) && (!((MOB)rider).isPlayer()) && (!((MOB)rider).amDestroyed()))
					riders.add(rider);
			}
			for(final Rider rider : riders)
				requestForeignTransfer((Environmental)rider, sent, carrier);
		}
		return true;
	}

	protected static Environmental boardableOf(final Environmental E)
	{
		final Room R = CMLib.map().roomLocation(E);
		final Area A = (R == null) ? null : R.getArea();
		if(!(A instanceof Boardable))
			return null;
		final Item I = ((Boardable)A).getBoardableItem();
		return (I instanceof Environmental) ? (Environmental)I : (Environmental)A;
	}

	protected void sendPlayerLater(final MOB mob)
	{
		final Session S = mob.session();
		if(S == null)
			return;
		CMLib.threads().scheduleRunnable(new Runnable()
		{
			@Override
			public void run()
			{
				final long deadline = System.currentTimeMillis() + (ACK_MS * 6);
				while(handsPending(targetHost, targetPort) && (System.currentTimeMillis() < deadline))
				{
					try
					{
						Thread.sleep(50);
					}
					catch(final InterruptedException e)
					{
						break;
					}
				}
				S.doPing(Session.SessionPing.PLAYERTRANSFER,
						new Pair<String,Integer>(targetHost, Integer.valueOf(targetPort)));
			}
		}, 100);
	}

	public Room aboardRoom(final Room R, final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException
	{
		if((doc == null) || (!doc.containsKey("foreign_aboard")))
			return R;
		final String shipID = doc.getCheckedString("foreign_aboard");
		Environmental ship = realFor(shipID);
		if((ship == null) && (R != null))
			ship = findNamed(R, shipID);
		if(!(ship instanceof Boardable))
			return R;
		final Area interior = ((Boardable)ship).getArea();
		if(interior == null)
			return R;
		final Enumeration<Room> rooms = interior.getProperMap();
		return rooms.hasMoreElements() ? rooms.nextElement() : R;
	}

	public boolean putAboardTie(final MiniJSON.JSONObject doc, final Environmental E, final String host, final int port)
			throws MiniJSON.MJSONException
	{
		final Environmental ship = boardableOf(E);
		if(ship == null)
			return false;
		doc.put("foreign_aboard", transferID(ship, host, port));
		return true;
	}

	protected static void handedOver(final Item item)
	{
		final Room R = CMLib.map().roomLocation(item);
		CMLib.map().registerWorldObjectDestroyed(((R == null) ? null : R.getArea()), R, item);
		CMLib.threads().scheduleRunnable(new Runnable()
		{
			@Override
			public void run()
			{
				if(!item.amDestroyed())
					item.destroy();
			}
		}, 1000);
	}

	protected MOB carrierFor(final Environmental E, final MOB hint)
	{
		if(E instanceof Rider)
		{
			final Environmental mount = (((Rider)E).riding() instanceof Environmental) ? (Environmental)((Rider)E).riding() : null;
			if(mount instanceof MOB)
			{
				MOB M = (MOB)mount;
				for(int c=0;(M != null) && (c<64);c++)
				{
					if((M.session() != null) && (M.session().getClientTelnetMode(Session.TELNET_MPCP)))
						return M;
					final Object up = (M instanceof Followable) ? ((Followable<?>)M).amFollowing() : null;
					M = (up instanceof MOB) ? (MOB)up : null;
				}
			}
			if(mount != null)
			{
				final Link L = linkOf(targetHost, targetPort, transferID(mount), mount.Name(), (mount instanceof Rideable));
				if(L != null)
				{
					final Environmental sentBy = (L.rider != null) ? L.rider : L.carrier;
					if((sentBy instanceof MOB)
					&&(((MOB)sentBy).session() != null)
					&&((MOB)sentBy).session().getClientTelnetMode(Session.TELNET_MPCP))
						return (MOB)sentBy;
				}
			}
		}
		if(E instanceof Rideable)
		{
			final Rideable mounted = (Rideable)E;
			for(int r=0;r<mounted.numRiders();r++)
			{
				final Rider rider = mounted.fetchRider(r);
				if(rider instanceof Environmental)
				{
					final MOB sentBy = carrierFor((Environmental)rider, null);
					if(sentBy != null)
						return sentBy;
				}
			}
		}
		if((hint != null) && (hint.session() != null) && (hint.session().getClientTelnetMode(Session.TELNET_MPCP)))
			return hint;
		if(E instanceof Boardable)
		{
			final Area interior = ((Boardable)E).getArea();
			if(interior != null)
			{
				for(final Enumeration<Room> r = interior.getCompleteMap(); r.hasMoreElements(); )
				{
					final Room I = r.nextElement();
					if(I == null)
						continue;
					for(final Enumeration<MOB> m = I.inhabitants(); m.hasMoreElements(); )
					{
						final MOB M = m.nextElement();
						if((M != null) && (M.session() != null) && (M.session().getClientTelnetMode(Session.TELNET_MPCP)))
							return M;
					}
				}
			}
		}
		return null;
	}

	protected static void handedOver(final MOB mob)
	{
		if(mob.amDestroyed()||mob.location()==null||mob.isPlayer())
			return;
		mob.basePhyStats().setRejuv(PhyStats.NO_REJUV);
		final MOB leader = mob.amFollowing();
		if(leader != null)
			mob.setFollowing(null);
		mob.destroy();
	}

	@Override
	public void bringMobHere(final MOB mob, final boolean andFollowers)
	{
		Log.debugOut("MPCP/Foreign", "bringMobHere '" + ((mob==null)?"null":mob.Name()) + "' into " + roomID());
		if((mob != null) && (mob.isPlayer()))
		{
			if(canTransfer(mob))
				CMLib.threads().scheduleRunnable(new PlayerTransfer(mob, this, mob.location(), targetHost, targetPort), 0);
			return;
		}
		if(!requestTransfer(mob))
			super.bringMobHere(mob, andFollowers);
	}

	@Override
	public void addInhabitant(final MOB mob)
	{
		Log.debugOut("MPCP/Foreign", "addInhabitant '" + ((mob==null)?"null":mob.Name()) + "' into " + roomID());
		if(mob != null)
		{
			Log.debugOut("MPCP/Foreign", "  mob '" + mob.Name() + "' entering doorway " + roomID() 
					+ " startRoom=" + ((mob.getStartRoom()==null)?"null":mob.getStartRoom().roomID()) 
					+ " loc=" + ((mob.location()==null)?"null":mob.location().roomID()) 
					+ " sess=" + ((mob.session()==null)?"null":mob.session().getAddress()));
		}
		if((mob != null) && (mob.isPlayer()))
			return;
		if(requestTransfer(mob))
			return;
		if((mob != null) && (mob.getStartRoom() != null) && (mob.getStartRoom() != this))
			mob.getStartRoom().bringMobHere(mob, false);
	}

	@Override
	public void moveItemTo(final Item item)
	{
		moveItemTo(item, Expire.Never);
	}

	@Override
	public void moveItemTo(final Item item, final Expire expire, final Move... moveFlags)
	{
		Log.debugOut("MPCP/Foreign", "moveItemTo '" + ((item==null)?"null":item.Name()) + "' into " + roomID());
		if(item == null)
			return;
		final ItemPossessor owner;
		synchronized(item)
		{
			owner = item.owner();
		}
		if(owner instanceof MOB)
			requestTransfer((MOB)owner);
		else
			requestForeignTransfer(item, new HashSet<MOB>());
	}

	@Override
	public void addItem(final Item item, final Expire expire)
	{
		Log.debugOut("MPCP/Foreign", "addItem '" + ((item==null)?"null":item.Name()) + "' into " + roomID());
		if(item != null)
			requestForeignTransfer(item, new HashSet<MOB>());
	}

	@Override
	public void addItem(final Item item)
	{
		addItem(item, Expire.Never);
	}

	@Override
	public String getHost()
	{
		return this.targetHost;
	}

	@Override
	public int getPort()
	{
		return this.targetPort;
	}

	@Override
	public void setForeignHost(String host, int port)
	{
		this.targetHost = host;
		this.targetPort = port;
	}

	private static final long LINK_MS = 30 * 60000;

	protected static final Map<String,Link> links = new ExpireHashMap<String,Link>(LINK_MS);

	protected static class Link
	{
		final String				host;
		final int					port;
		final String				id;
		final String				name;
		final boolean				rideable;
		Environmental				real		= null;
		Environmental				placeholder	= null;
		Environmental				rider		= null;
		Environmental				carrier		= null;
		final List<Environmental>	holders		= new ArrayList<Environmental>();

		protected Link(final String host, final int port, final String id, final String name, final boolean rideable)
		{
			this.host = host;
			this.port = port;
			this.id = id;
			this.name = name;
			this.rideable = rideable;
		}
	}

	private String dbID(final Environmental E)
	{
		if(E instanceof DBIdentifiable)
		{
			final String id = ((DBIdentifiable)E).databaseID();
			if((id != null) && (id.length() > 0))
				return id;
		}
		return "";
	}

	@Override
	public String transferID(final Environmental E, final String host, final int port)
	{
		if(E == null)
			return "";
		final String known = findID(E);
		if(known.length() > 0)
			return known;
		final String id = "f" + UUID.randomUUID().toString();
		final Link L = linkOf(host, port, id, E.Name(), E instanceof Rideable);
		if(L != null)
			L.real = E;
		return id;
	}

	protected static Environmental realFor(final String id)
	{
		if((id == null) || (id.length() == 0))
			return null;
		synchronized(links)
		{
			for(final Link L : links.values())
			{
				if((L.id != null) && (L.id.equalsIgnoreCase(id)) && (L.real != null) && (!gone(L.real)))
					return L.real;
			}
		}
		return null;
	}

	protected static String findID(final Environmental E)
	{
		synchronized(links)
		{
			for(final Link L : links.values())
			{
				if((L.real != null) && (L.real == E))
					return L.id;
			}
		}
		return "";
	}



	protected static Link linkOf(final String host, final int port, final String id, final String name, final boolean rideable)
	{
		if((id == null) || (id.length() == 0))
			return null;
		synchronized(links)
		{
			Link L = links.get(id);
			if(L == null)
			{
				L = new Link(host, port, id, name, rideable);
				links.put(id, L);
			}
			return L;
		}
	}

	protected static boolean gone(final Environmental E)
	{
		return (E == null) || ((E instanceof MOB) && (((MOB)E).amDestroyed()));
	}

	protected static boolean same(final Physical P, final String name, final String id)
	{
		if((P == null) || (!P.Name().equalsIgnoreCase(name)))
			return false;
		if((id == null) || (id.length() == 0))
			return true;
		if(P instanceof DBIdentifiable)
		{
			final String dbid = ((DBIdentifiable)P).databaseID();
			if((dbid != null) && (dbid.length() > 0) && (dbid.equalsIgnoreCase(id)))
				return true;
		}
		return id.equalsIgnoreCase(findID(P));
	}

	protected static Environmental findNamed(final Room R, final String id)
	{
		if((R == null) || (id == null) || (id.length() == 0))
			return null;
		for(final Enumeration<MOB> e = R.inhabitants(); e.hasMoreElements(); )
		{
			final MOB M = e.nextElement();
			if(id.equals("" + M) || id.equals("" + M.Name()))
				return M;
		}
		for(final Enumeration<Item> e = R.items(); e.hasMoreElements(); )
		{
			final Item I = e.nextElement();
			if(id.equals("" + I) || id.equals("" + I.Name()))
				return I;
		}
		return null;
	}

	protected static Environmental findHere(final Room R, final String name, final String id)
	{
		if(R == null)
			return null;
		for(final Enumeration<MOB> e = R.inhabitants(); e.hasMoreElements(); )
		{
			final MOB M = e.nextElement();
			if(same(M, name, id))
				return M;
		}
		for(final Enumeration<Item> e = R.items(); e.hasMoreElements(); )
		{
			final Item I = e.nextElement();
			if(same(I, name, id))
				return I;
		}
		return null;
	}

	protected static Environmental placeholder(final String host, final int port, final String name, final String id, final boolean rideable)
	{
		final Physical P = rideable ? (Physical)CMClass.getItem("ForeignRideable") : (Physical)CMClass.getMOB("ForeignMOB");
		if(P == null)
			return null;
		P.setName(name);
		P.basePhyStats().setLevel(1);
		P.recoverPhyStats();
		if(P instanceof ForeignObject)
			((ForeignObject)P).setForeignHost(host, port);
		if(P instanceof DBIdentifiable)
			((DBIdentifiable)P).setDatabaseID(id);
		Log.debugOut("MPCP/Foreign", "standing in for '" + name + "' (" + id + ") from " + host + ":" + port
				+ " @" + Integer.toHexString(System.identityHashCode(P)));
		return P;
	}

	protected static Environmental resolve(final Environmental arrived, final Room R, final String host, final int port,
			final String name, final String id, final boolean rideable, final boolean floating)
	{
		final Link L = linkOf(host, port, id, name, rideable);
		if(L == null)
			return null;
		synchronized(L)
		{
			if(L.real != null)
			{
				if(!gone(L.real))
					return L.real;
				L.real = null;
			}
			final Environmental named = findNamed(R, id);
			if(named != null)
			{
				L.real = named;
				return named;
			}
			final Environmental here = findHere(R, name, id);
			if(here != null)
			{
				L.real = here;
				return here;
			}
			if(!floating)
				return null;
			if(L.placeholder == null)
				L.placeholder = placeholder(host, port, name, id, rideable);
			if(L.placeholder == null)
				return null;
			if((arrived != null) && (L.placeholder != arrived))
			{
				boolean known = false;
				for(final Environmental H : L.holders)
				{
					if(H == arrived)
					{
						known = true;
						break;
					}
				}
				if(!known)
					L.holders.add(arrived);
			}
			return L.placeholder;
		}
	}

	protected static void takeOver(final Link L, final Environmental arrived)
	{
		final Environmental P = (L == null) ? null : L.placeholder;
		if((P == null) || (arrived == null) || (P == arrived))
			return;
		synchronized(L)
		{
			L.placeholder = null;
			final List<Environmental> holders = new ArrayList<Environmental>(L.holders);
			L.holders.clear();
			for(final Environmental H : holders)
			{
				if(gone(H))
					continue;
				if((H instanceof Rider) && (((Rider)H).riding() == P))
					((Rider)H).setRiding((arrived instanceof Rideable) ? (Rideable)arrived : null);
				if((H instanceof MOB) && (((MOB)H).amFollowing() == P))
					((MOB)H).setFollowing((arrived instanceof MOB) ? (MOB)arrived : null);
			}
		}
		if(P instanceof Rider)
		{
			final Rideable riding = ((Rider)P).riding();
			if(riding != null)
			{
				((Rider)P).setRiding(null);
				if((arrived instanceof Rider) && (((Rider)arrived).riding() == null))
					((Rider)arrived).setRiding(riding);
			}
		}
		if(P instanceof Rideable)
		{
			final Rideable wasRidden = (Rideable)P;
			final List<Rider> riders = new ArrayList<Rider>(wasRidden.numRiders());
			for(int r=0;r<wasRidden.numRiders();r++)
			{
				final Rider rider = wasRidden.fetchRider(r);
				if((rider != null) && (rider != arrived))
					riders.add(rider);
			}
			for(final Rider rider : riders)
				rider.setRiding((arrived instanceof Rideable) ? (Rideable)arrived : null);
		}
		if(P instanceof MOB)
		{
			final MOB standIn = (MOB)P;
			final MOB leader = standIn.amFollowing();
			if(leader != null)
			{
				standIn.setFollowing(null);
				if((arrived instanceof MOB) && (((MOB)arrived).amFollowing() == null))
					((MOB)arrived).setFollowing(leader);
			}
			final List<MOB> followers = new ArrayList<MOB>(standIn.numFollowers());
			for(final Enumeration<Pair<MOB,Short>> f = standIn.followers(); f.hasMoreElements(); )
			{
				final MOB fol = f.nextElement().first;
				if((fol != null) && (fol != arrived))
					followers.add(fol);
			}
			for(final MOB fol : followers)
				fol.setFollowing((arrived instanceof MOB) ? (MOB)arrived : null);
		}
		Log.debugOut("MPCP/Foreign", "the real '" + arrived.Name() + "' has arrived; dropping its stand-in");
		P.destroy();
	}

	@Override
	public void registerArrival(final Environmental E, final String host, final int port, final MiniJSON.JSONObject doc)
	throws MiniJSON.MJSONException
	{
		if((E == null) || (doc == null))
			return;
		final String id = doc.containsKey("foreign_id") ? doc.getCheckedString("foreign_id") : "";
		final String dbid = doc.containsKey("foreign_dbid") ? doc.getCheckedString("foreign_dbid") : "";
		if((dbid.length() > 0) && (E instanceof DBIdentifiable))
		{
			final String have = ((DBIdentifiable)E).databaseID();
			if((have == null) || (have.length() == 0))
				((DBIdentifiable)E).setDatabaseID(dbid);
		}
		final Link L = linkOf(host, port, id, E.Name(), E instanceof Rideable);
		if(L == null)
			return;
		synchronized(L)
		{
			L.real = E;
			if(L.placeholder != null)
				takeOver(L, E);
		}
	}

	@Override
	public boolean putMountTie(final MiniJSON.JSONObject doc, final Environmental E, final String host, final int port)
	{
		final Rideable riding = ((E instanceof Rider) && (((Rider)E).riding() instanceof Environmental)) ? ((Rider)E).riding() : null;
		if(riding != null)
		{
			doc.put("foreign_ridden", ((Environmental)riding).Name());
			doc.put("foreign_ridden_id", transferID((Environmental)riding, host, port));
			return true;
		}
		for(final Link L : links.values())
		{
			if((L.rider == E) && (L.id.length() > 0))
			{
				doc.put("foreign_ridden", L.name);
				doc.put("foreign_ridden_id", L.id);
				return true;
			}
		}
		return false;
	}

	@Override
	public void linkArrival(final Room R, final Environmental E, final String host, final int port,
			final MiniJSON.JSONObject doc, final boolean floating) throws MiniJSON.MJSONException
	{
		if((E == null) || (doc == null))
			return;
		registerArrival(E, host, port, doc);
		final String followName = doc.containsKey("foreign_follow") ? doc.getCheckedString("foreign_follow") : "";
		final String followID = doc.containsKey("foreign_follow_id") ? doc.getCheckedString("foreign_follow_id") : "";
		final String riddenName = doc.containsKey("foreign_ridden") ? doc.getCheckedString("foreign_ridden") : "";
		final String riddenID = doc.containsKey("foreign_ridden_id") ? doc.getCheckedString("foreign_ridden_id") : "";
		Log.debugOut("MPCP/Foreign", "linking '" + E.Name() + "' from " + host + ":" + port
				+ " follow='" + followName + "' (" + followID + ") ridden='" + riddenName + "' (" + riddenID + ")");
		if((followName.length() > 0) && (E instanceof MOB))
		{
			final Link L = linkOf(host, port, followID, followName, false);
			if(L != null)
			synchronized(L)
			{
				final Environmental leader = resolve(E, R, host, port, followName, followID, false, floating);
				if((leader instanceof MOB) && (leader != E))
				{
					((MOB)E).setFollowing((MOB)leader);
					Log.debugOut("MPCP/Foreign", "follow set '" + E.Name() + "' -> '" + leader.Name()
							+ "' follows=" + ((((MOB)E).amFollowing() == null) ? "null" : ((MOB)E).amFollowing().Name())
							+ " listed=" + ((MOB)leader).isFollowedBy((MOB)E)
							+ " onList=" + ((MOB)leader).numFollowers());
				}
			}
		}
		if((riddenName.length() > 0) && (E instanceof Rider))
		{
			final Link L = linkOf(host, port, riddenID, riddenName, true);
			if(L != null)
			synchronized(L)
			{
				final Environmental mount = resolve(E, R, host, port, riddenName, riddenID, true, floating);
				if((mount instanceof Rideable) && (mount != E))
				{
					((Rider)E).setRiding((Rideable)mount);
					Log.debugOut("MPCP/Foreign", "ride set '" + E.Name() + "' -> '" + mount.Name()
							+ "' riding=" + ((((Rider)E).riding() == null) ? "null" : ((Rider)E).riding().Name()));
				}
			}
		}
	}
}
