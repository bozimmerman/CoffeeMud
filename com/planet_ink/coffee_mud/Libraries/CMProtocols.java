package com.planet_ink.coffee_mud.Libraries;
import com.planet_ink.coffee_mud.core.exceptions.BadEmailAddressException;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_web.util.CWThread;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.CMProps.ListFile;
import com.planet_ink.coffee_mud.core.CMProps.Str;
import com.planet_ink.coffee_mud.core.CMSecurity.DbgFlag;
import com.planet_ink.coffee_mud.core.MiniJSON.JSONObject;
import com.planet_ink.coffee_mud.core.MiniJSON.MJSONException;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.CharCreationLibrary.LoginSession;
import com.planet_ink.coffee_mud.Libraries.interfaces.IntermudInterface.InterProto;
import com.planet_ink.coffee_mud.Libraries.interfaces.PlayerLibrary.ThinPlayer;
import com.planet_ink.coffee_mud.Libraries.interfaces.ProtocolLibrary.InProto;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.GridZones.XYVector;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.PlayerStats.IMudTransferData;
import com.planet_ink.coffee_mud.Common.interfaces.Session.SessionPing;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.Locales.ForeignRoom;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

import java.io.*;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.*;
import java.util.Map.Entry;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.mozilla.javascript.*;
import org.mozilla.javascript.optimizer.*;
/*
   Copyright 2013-2026 Bo Zimmerman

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
public class CMProtocols extends StdLibrary implements ProtocolLibrary
{
	@Override
	public String ID()
	{
		return "CMProtocols";
	}

	private final Map<String,Object> llmModels = new Hashtable<String, Object>();
	private URLClassLoader llmClassLoader = null;
	private static final Long DEFAULT_LLM_TIMEOUT_SECONDS = Long.valueOf(20);

	private static enum MPCPSessionTask
	{
		TRANSFER,
		RETURN,
		SWAP
	}

	private static final long	MPCP_SWAP_TIMEOUT_MS	= 15000;
	private static final long	MPCP_OFFER_TIMEOUT_MS	= 30000;

	private final Map<Session, MiniJSON.JSONObject> mpcpSwapInfos = 
			Collections.synchronizedMap(new WeakHashMap<Session, MiniJSON.JSONObject>());
	private final Map<Session, Triad<String,MOB,Long>> mpcpSessionSwaps = 
			Collections.synchronizedMap(new WeakHashMap<Session, Triad<String,MOB,Long>>());

	/** mobname -> playing session, offered target, and offer id, until verdict/timeout */
	private final Map<String, Triad<Session, Pair<String, Integer>, String>> mpcpOffers =
			new Hashtable<String, Triad<Session, Pair<String, Integer>, String>>();
	@Override
	public boolean sendMPCPPlayerUpdate(final MOB mob, final Session sess)
	{
		final IMudTransferData xfer = (mob != null) && (mob.playerStats() != null) ? 
				mob.playerStats().getIMudTransferData() : null;
		if(xfer == null)
			return false;
		final String xml = B64Encoder.B64encodeAndCompressString( 
				playerTransferXML(mob));
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		doc.put("target_host", xfer.host);
		doc.put("target_port", Long.valueOf(xfer.port));
		sendMPCPChunks(sess, "Forward", "payload", xml, doc);
		return true;
	}

	/** Breaks data into <=32768-char MPCP doc chunks, optionally seeded with base fields */
	private void sendMPCPChunks(final Session sess, final String command, final String chunkVar,
			final String data, final MiniJSON.JSONObject base)
	{
		if((sess == null) || (data == null))
			return;
		for(int i=0;i<data.length();i+=32768)
		{
			final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
			if(base != null)
				doc.putAll(base);
			if(i+32768 < data.length())
			{
				doc.put(chunkVar, data.substring(i, i+32768));
				doc.put("partial", Boolean.TRUE);
			}
			else
				doc.put(chunkVar, data.substring(i));
			sess.sendInlineCommand(InProto.MPCP, command, doc.toString());
		}
	}

	@Override
	public boolean sendMPCPTransfer(final MOB carrier, final String host, final int port, final String payload)
	{
		if((host == null) 
		|| (host.length() == 0) 
		|| (port <= 0)
		|| (payload == null) 
		|| (payload.length() == 0))
			return false;
		final Session channel = ((carrier == null) || (carrier.session() == null)) ? null : carrier.session();
		if((channel == null) 
		|| (!channel.getClientTelnetMode(Session.TELNET_MPCP)))
		{
			Log.errOut("MPCP/Foreign", "no session with the proxy to carry it across.");
			return false;
		}
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		doc.put("target_host", host);
		doc.put("target_port", Long.valueOf(port));
		Log.sysOut("MPCP/Foreign", "sending " + payload.length() + " bytes to " + host + ":" + port + " on '" + ((carrier==null)?"nobody":carrier.Name()) + "'");
		sendMPCPChunks(channel, "Forward", "payload", payload, doc);
		return true;
	}

	/**
	 * Unpacks a mob or an item which arrived from another mud.  Nothing is
	 * decided here: it is put down in the room it was sent to, and the room
	 * tells everything already in it that it happened.
	 *
	 * @param obj the transfer document
	 */
	private void processForeignTransfer(final Session session, final MiniJSON.JSONObject obj, final String srcHost, final int srcPort) throws MiniJSON.MJSONException
	{
		Environmental arrived = null;
		final String className = obj.containsKey("foreign_class") ? obj.getCheckedString("foreign_class") : "";
		final String miscText = obj.containsKey("foreign_text") ? obj.getCheckedString("foreign_text") : "";
		final String roomID = obj.containsKey("foreign_room") ? obj.getCheckedString("foreign_room") : "";
		if(className.length() == 0)
		{
			Log.errOut("MPCP/Foreign", "A transfer arrived with no class.");
			return;
		}
		{
			String str = "received class=" + className + " room=" + roomID; 
			for(final String logs : new String[] {"foreign_mob","foreign_item","foreign_follow","foreign_ridden"})
			{
				if(obj.containsKey(logs))
					str+=" "+logs+"="+obj.getCheckedString(logs);
			}
			if(obj.containsKey("foreign_id"))
				str+=" id="+obj.getCheckedString("foreign_id");
			Log.debugOut("MPCP/Foreign", str);
		}
		Room R = (roomID.length() > 0) ? CMLib.map().getRoom(roomID) : null;
		if(R == null)
		{
			Log.errOut("MPCP/Foreign", "'" + className + "' arrived for room '" + roomID + "', which is not here.");
			return;
		}
		R = aboardRoom(R, obj);
		if(obj.containsKey("foreign_mob"))
		{
			MOB mob = CMClass.getMOB(className);
			if(mob == null)
			{
				Log.errOut("MPCP/Foreign", "Unknown mob class '" + className + "'.");
				return;
			}
			mob.setMiscText(miscText);
			if(obj.containsKey("foreign_mob"))
				mob.setName(obj.getCheckedString("foreign_mob"));
			if(obj.containsKey("foreign_level"))
				mob.basePhyStats().setLevel((int)obj.getCheckedLong("foreign_level").longValue());
			mob.recoverPhyStats();
			mob.recoverCharStats();
			mob.recoverMaxState();
			mob.resetToMaxState();
			MOB alreadyHere = null;
			for(final Enumeration<MOB> e = R.inhabitants(); e.hasMoreElements(); )
			{
				final MOB M = e.nextElement();
				if((M != null) && (M.ID().equals(mob.ID()))
				&&(M.Name().equalsIgnoreCase(mob.Name())))
				{
					alreadyHere = M;
					break;
				}
			}
			Log.debugOut("MPCP/Foreign", "placing " + className + " in " + R.roomID() + "@" + System.identityHashCode(R) 
				+ ": alreadyHere=" + ((alreadyHere==null)?"no":alreadyHere.Name()));
			if(alreadyHere != null)
			{
				mob.destroy();
				mob = alreadyHere;
			}
			else
			{
				registerArrival(mob, srcHost, srcPort, obj);
				mob.bringToLife(R, false);
			}
			linkArrival(R, mob, srcHost, srcPort, obj, (!mob.isPlayer()));
			arrived = mob;
		}
		else
		{
			final Item item = CMClass.getItem(className);
			if(item == null)
			{
				Log.errOut("MPCP/Foreign", "Unknown item class '" + className + "'.");
				return;
			}
			item.setMiscText(miscText);
			if(obj.containsKey("foreign_item"))
				item.setName(obj.getCheckedString("foreign_item"));
			item.recoverPhyStats();
			registerArrival(item, srcHost, srcPort, obj);
			R.addItem(item, ItemPossessor.Expire.Never);
			CMLib.map().registerWorldObjectLoaded(R.getArea(), R, item);
			if(item instanceof Boardable)
			{
				((Boardable)item).dockHere(R);
				final Area inner = ((Boardable)item).getArea();
				if(inner != null)
					inner.setAreaState(Area.State.ACTIVE);
			}
			linkArrival(R, item, srcHost, srcPort, obj, true);
			arrived = item;
			final MOB dropMob = CMLib.map().getFactoryMOB(R);
			R.show(dropMob, item, CMMsg.MSG_DROP, null);
			dropMob.destroy();
		}
		sendForeignAck(session, obj, arrived, srcHost, srcPort);
	}


	private void sendForeignAck(final Session session, final MiniJSON.JSONObject obj, final Environmental arrived,
			final String srcHost, final int srcPort)
	{
		if((session == null)
		|| (arrived == null)
		|| (srcHost == null)
		|| (srcHost.length() == 0)
		|| (srcPort <= 0))
			return;
		try
		{
			final MiniJSON.JSONObject ack = new MiniJSON.JSONObject();
			ack.put("foreign_ack", obj.containsKey("foreign_seq") ? obj.getCheckedString("foreign_seq") : "");
			ack.put("foreign_name", "" + arrived);
			final MiniJSON.JSONObject envelope = new MiniJSON.JSONObject();
			envelope.put("target_host", srcHost);
			envelope.put("target_port", Long.valueOf(srcPort));
			sendMPCPChunks(session, "Forward", "payload", ack.toString(), envelope);
		}
		catch(final MiniJSON.MJSONException e)
		{
			Log.errOut("MPCP/Foreign", e);
		}
	}

	private String mergeForeignMPCPPlayerXML(final MiniJSON.JSONObject doc, final Room R,
			final String host, final int port, final boolean returned) throws MiniJSON.MJSONException
	{
		final String xmlB64 = doc.containsKey("mob_xml") ? doc.getCheckedString("mob_xml") : "";
		if(xmlB64.length() == 0)
			return "no player data";
		final List<MOB> mobs = new ArrayList<MOB>(1);
		final String err = CMLib.coffeeMaker().addPlayersAndAccountsFromXML(
			B64Encoder.B64decodeAndDecompressString(xmlB64), null, mobs, null);
		if((err.length() > 0) || (mobs.size() == 0))
			return "bad player xml: " + err;
		final MOB incoming = mobs.get(0);
		MOB local = CMLib.players().getPlayer(incoming.Name());
		if(local == null)
			local = CMLib.players().getLoadPlayer(incoming.Name());
		if((local == null) || (local.playerStats() == null))
		{
			CMLib.players().mergePlayer(incoming, null);
			return "unknown player: " + incoming.Name();
		}
		if(CMLib.flags().isInTheGame(local, true) && (!returned))
		{
			CMLib.players().mergePlayer(incoming, null);
			return "player logged in locally: " + incoming.Name();
		}
		if((!returned) && (incoming.playerStats().getLastDateTime() < local.playerStats().getLastDateTime()))
		{
			CMLib.players().mergePlayer(incoming, null);
			return "";
		}
		incoming.playerStats().setPassword(local.playerStats().getPasswordStr());
		incoming.playerStats().setEmail(local.playerStats().getEmail());
		incoming.playerStats().setAccount(local.playerStats().getAccount());
		incoming.setStartRoom(local.getStartRoom());
		final PlayerStats.IMudTransferData xfer = local.playerStats().getIMudTransferData();
		final boolean weAreHome = (xfer != null) && (xfer.host != null) && xfer.host.equalsIgnoreCase(host)
				&& (xfer.port == port);
		final List<MOB> arrivingFollowers = new ArrayList<MOB>(incoming.numFollowers());
		for(int f=0;f<incoming.numFollowers();f++)
		{
			final MOB fol = incoming.fetchFollower(f);
			if(fol != null)
				arrivingFollowers.add(fol);
		}
		final List<Item> localExtItems = new ArrayList<Item>();
		for(final Enumeration<Item> i=local.playerStats().getExtItems().items();i.hasMoreElements();)
		{
			final Item I = i.nextElement();
			if(I != null)
				localExtItems.add(I);
		}
		if(returned)
			incoming.playerStats().setIMudTransferData(null);
		else
			incoming.playerStats().setIMudTransferData(
				new PlayerStats.IMudTransferData(host, port, System.currentTimeMillis(), true));
		CMLib.players().mergePlayer(incoming, local);
		if(weAreHome)
		{
			mergeForeignFollowers(local, arrivingFollowers);
			mergeForeignExtItems(local, localExtItems);
			Log.debugOut("MPCP/Foreign", "merged followers=" + local.numFollowers() + " arriving=" + arrivingFollowers.size() + " " + describeFollowers(local));
		}
		linkArrival(R, local, host, port, doc, false);
		CMLib.players().addPlayer(local);
		CMLib.players().savePlayer(local);
		return "";
	}

	private static boolean sameForeignThing(final Physical A, final Physical B)
	{
		if((A == null) || (B == null))
			return false;
		return CMClass.classID(A).equalsIgnoreCase(CMClass.classID(B))
			&& A.Name().equalsIgnoreCase(B.Name());
	}

	private void mergeForeignFollowers(final MOB local, final List<MOB> arriving)
	{
		for(final MOB fol : arriving)
		{
			MOB counterpart = null;
			for(int f=0;f<local.numFollowers();f++)
			{
				final MOB here = local.fetchFollower(f);
				if((here != null) && (here != fol) && (sameForeignThing(here, fol)))
				{
					counterpart = here;
					break;
				}
			}
			if(counterpart == null)
				local.addFollower(fol, -1);
			else
			{
				local.delFollower(counterpart);
				counterpart.destroy();
				fol.basePhyStats().setRejuv(PhyStats.NO_REJUV);
				fol.recoverPhyStats();
				fol.recoverCharStats();
				fol.recoverMaxState();
				fol.resetToMaxState();
				makeReal(fol);
				fol.setFollowing(null);
				local.addFollower(fol, -1);
			}
		}
	}

	private String playerTransferXML(final MOB mob)
	{
		final List<MOB> copies = detachForeignCopies(mob);
		try
		{
			return CMLib.coffeeMaker().getPlayerTransferXML(mob);
		}
		finally
		{
			reattachForeignCopies(mob, copies);
		}
	}

	private String describeFollowers(final MOB local)
	{
		final StringBuilder str=new StringBuilder("");
		for(int f=0;f<local.numFollowers();f++)
		{
			final MOB fol=local.fetchFollower(f);
			if(fol == null)
				str.append(" null");
			else
				str.append(" "+fol.Name()+"("+fol+" copy="+isForeignCopy(fol)+")");
		}
		return str.toString();
	}

	private static void mergeForeignExtItems(final MOB local, final List<Item> kept)
	{
		for(final Item I : kept)
		{
			boolean found = false;
			for(final Enumeration<Item> e=local.playerStats().getExtItems().items();(!found)&&e.hasMoreElements();)
			{
				final Item here = e.nextElement();
				if((here != null) && (sameForeignThing(here, I)))
					found = true;
			}
			if(!found)
				local.playerStats().getExtItems().addItem(I);
		}
	}

	
	@Override
	@SuppressWarnings("unchecked")
	public void doMPCPCommand(final Session session, final SessionPing ping, final Object obj)
	{
		if(session == null)
			return;
		final MOB mob = session.mob();
		if(ping == SessionPing.SESSIONSWAP)
		{
			if((!(obj instanceof Pair<?,?>))||(mob == null))
				return;
			sendMPCPSessionInfo(session);
			final MiniJSON.JSONObject swapDoc = new MiniJSON.JSONObject();
			swapDoc.put("task", MPCPSessionTask.SWAP.name().toLowerCase());
			swapDoc.put("mobname", mob.Name());
			final String redirectId=UUID.randomUUID().toString();
			final Triad<String,MOB,Long> swapState=new Triad<String,MOB,Long>(redirectId,mob,Long.valueOf(System.currentTimeMillis()));
			mpcpSessionSwaps.put(session, swapState);
			final Pair<?,?> tgtP=(Pair<?,?>)obj;
			CMLib.threads().scheduleRunnable(new Runnable()
			{
				@Override
				public void run()
				{
					if(!mpcpSessionSwaps.remove(session, swapState))
						return; // swap result arrived in time
					Log.errOut("MPCP/Swap","Swap for '"+mob.Name()+"' ("+redirectId+") timed out with no result from "
							+ tgtP.first+":"+tgtP.second);
					if((mob!=null)
					&&(mob.playerStats()!=null)
					&&(mob.playerStats().getIMudTransferData()!=null))
					{
						mob.playerStats().setIMudTransferData(null);
						CMLib.players().savePlayer(mob);
					}
				}
			}, MPCP_SWAP_TIMEOUT_MS);
			swapDoc.put("redirect_id", redirectId);
			swapDoc.put("target_host", ((Pair<?,?>)obj).first.toString());
			swapDoc.put("target_port", ((Pair<?,?>)obj).second);
			session.sendInlineCommand(InProto.MPCP,"Transfer", swapDoc.toString());
		}
		else
		if(ping == SessionPing.PLAYERTRANSFER)
		{
			if((mob != null) && (obj instanceof Pair<?,?>))
			{
				final IMudTransferData fxfer = (mob.playerStats() != null)
						? mob.playerStats().getIMudTransferData() : null;
				final Pair<String,Integer> tgt=(Pair<String,Integer>)obj;
				if((fxfer != null)
				&&(!fxfer.isLocal)
				&&(fxfer.host != null)
				&&(tgt.first != null)
				&&(tgt.second != null)
				&&(fxfer.host.equalsIgnoreCase(tgt.first))
				&&(fxfer.port == tgt.second.intValue()))
					sendMPCPTransfer(session, mob, tgt, MPCPSessionTask.RETURN.name().toLowerCase());
				else
					sendMPCPOffer(session, mob, tgt);
			}
		}
		else
		if(ping == SessionPing.PLAYERSAVE)
			sendMPCPSessionInfo(session);
	}

	private void sendMPCPSessionInfo(final Session session)
	{
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		for(final String stat : session.getStatCodes())
			doc.put(stat.toLowerCase(), session.getStat(stat));
		doc.remove("lastmsg");
		session.sendInlineCommand(InProto.MPCP,"SessionInfo", doc.toString());
	}

	@Override
	public MOB processMPCPTransfer(final Session S, final String command, final MiniJSON.JSONObject obj)
	{
		if((S == null) || (command == null) || (obj == null))
			return null;
		try
		{
			final String srcHost = obj.containsKey("source_ip")
					? obj.getCheckedString("source_ip")
					: ((obj.containsKey("target_host")) ? obj.getCheckedString("target_host") : "");
			final int srcPort = obj.containsKey("source_port") ? (int)obj.getCheckedLong("source_port").longValue()
					: ((obj.containsKey("target_port")) ? (int)obj.getCheckedLong("target_port").longValue() : -1);
			if(command.equalsIgnoreCase("forward"))
			{
				final String payload = obj.getCheckedString("payload");
				if((payload != null) && (payload.length() > 0))
				{
					if(payload.startsWith("{"))
					{
						final MiniJSON.JSONObject payloadObj;
						try
						{
							payloadObj = new MiniJSON().parseObject(payload);
						}
						catch(final MiniJSON.MJSONException e)
						{
							Log.errOut("MPCP/Forward", "Malformed forward payload: "+e.getMessage());
							return null;
						}
						if(payloadObj.containsKey("mpcp_offer"))
						{
							processMPCPOffer(S, payloadObj, srcHost, srcPort);
							return null;
						}
						if(payloadObj.containsKey("mpcp_offer_response"))
						{
							processMPCPOfferResponse(S, payloadObj);
							return null;
						}
						if(payloadObj.containsKey("swap_result"))
						{
							processMPCPSwapResult(payloadObj);
							return null;
						}
						if(payloadObj.containsKey("clear_transfer"))
						{
							try
							{
								final String name = CMStrings.capitalizeAndLower(
									payloadObj.getCheckedString("clear_transfer"));
								final MOB mob = CMLib.players().getLoadPlayer(name);
								if((mob != null) && (mob.playerStats() != null))
								{
									final PlayerStats.IMudTransferData X = mob.playerStats().getIMudTransferData();
									if((X != null) 
									&&(X.isLocal)
									&&(X.host != null) 
									&&(X.host.equalsIgnoreCase(srcHost))
									&&(X.port == srcPort))
									{
										mob.playerStats().setIMudTransferData(null);
										CMLib.database().DBUpdatePlayer(mob);
									}
								}
							}
							catch(final Exception e)
							{
								Log.errOut("MPCP/Swap",e);
							}
						}
						if(payloadObj.containsKey("foreign_ack"))
						{
							{
								try
								{
									receivedAck(payloadObj);
								}
								catch(final MiniJSON.MJSONException e)
								{
									Log.errOut("MPCP/Foreign", e);
								}
							}
							return null;
						}
						if(payloadObj.containsKey("foreign_mob") || payloadObj.containsKey("foreign_item"))
						{
							try
							{
								processForeignTransfer(S, payloadObj, srcHost, srcPort);
							}
							catch(final MiniJSON.MJSONException e)
							{
								Log.errOut("MPCP/Foreign", e);
							}
							return null;
						}
						return null;
					}
					// a bare player document, with nothing said about ties
					final MiniJSON.JSONObject playerDoc = new MiniJSON.JSONObject();
					playerDoc.put("mob_xml", payload);
					final String mErr = mergeForeignMPCPPlayerXML(playerDoc, null, srcHost, srcPort, false);
					if(mErr.length() > 0)
						Log.errOut("MPCP/Forward", mErr);
				}
				return null;
			}
			if(!command.equalsIgnoreCase("sessioninfo"))
			{
				final MOB mob=S.mob();
				if((mob!=null) && CMSecurity.isAllowedEverywhere(mob, CMSecurity.SecFlag.SHUTDOWN))
				{
					final Command C = CMClass.getCommand("ProxyCtl");
					if(C!=null)
					{
						try
						{
							C.execute(mob, new XVector<String>("PROXYCTL",command,obj.toString()),
									MUDCmdProcessor.METAFLAG_ASMESSAGE);
						}
						catch(final IOException e)
						{
							Log.errOut("MPCP", e);
						}
					}
				}
				return null;
			}
			final String task = obj.containsKey("task") ? obj.getCheckedString("task") : "";
			if((!obj.containsKey("mob_xml")) || (obj.getCheckedString("mob_xml").length() == 0))
			{
				if(MPCPSessionTask.SWAP.name().equalsIgnoreCase(task) && (S.mob() == null))
				{
					final MOB swapM = processMPCPSessionSwap(S, obj);
					restoreMPCPSessionStats(S, obj);
					return swapM;
				}
				restoreMPCPSessionStats(S, obj);
				return null;
			}
			final String originRoom = obj.containsKey("origin_room") ? obj.getCheckedString("origin_room") : "";
			final List<MOB> mobs = new ArrayList<MOB>(1);
			try
			{
				CMLib.coffeeMaker().addPlayersAndAccountsFromXML(
					B64Encoder.B64decodeAndDecompressString(obj.getCheckedString("mob_xml")), null, mobs, null);
			}
			catch(final Exception e)
			{
				Log.errOut("MPCP/Transfer", "XML parse failure: "+e.getMessage());
				S.println(L("Your transfer could not be completed."));
				S.logout(false);
				return null;
			}
			if(mobs.size() == 0)
			{
				Log.errOut("MPCP/Transfer", "XML parse produced no players.");
				S.println(L("Your transfer could not be completed."));
				S.logout(false);
				return null;
			}
			restoreMPCPSessionStats(S, obj);
			if(MPCPSessionTask.RETURN.name().equalsIgnoreCase(task))
			{
				final String name = CMStrings.capitalizeAndLower(mobs.get(0).Name());
				Room R = CMLib.map().getRoom(originRoom);
				if(R == null)
					R = CMLib.map().getArrivalRoom(srcHost, srcPort, originRoom);
				R = aboardRoom(R, obj);
				final String mErr = mergeForeignMPCPPlayerXML(obj, R, srcHost, srcPort, true);
				if(mErr.length() > 0)
				{
					S.println(L("Your return could not be completed: @x1", mErr));
					S.logout(false);
					return null;
				}
				final MOB homeM = CMLib.players().getPlayer(name);
				Log.debugOut("MPCP/Foreign", "RETURN branch: homeM=" + ((homeM==null)?"null":homeM.Name()) + " R=" + ((R==null)?"null":R.roomID()) + " loc=" + ((homeM==null||homeM.location()==null)?"null":homeM.location().roomID()));
				if((homeM != null) && (R != null))
				{
					homeM.setStartRoom(R);
					homeM.setLocation(R);
				}
				if((homeM != null) && (!CMLib.flags().isInTheGame(homeM, true)))
					return homeM;
				if((homeM != null) && (homeM.session() == S))
					return null;
				S.println(L("You have returned home.  @x1 is already active here.  Goodbye!",
						(homeM != null) ? homeM.Name() : name));
				S.logout(false);
				return null;
			}
			MOB incomingM = mobs.get(0);
			for(int f=incomingM.numFollowers()-1;f>=0;f--)
			{
				final MOB fol = incomingM.fetchFollower(f);
				if(fol != null)
				{
					incomingM.delFollower(fol);
					fol.destroy();
				}
			}
			if(CMLib.players().playerExists(incomingM.Name()))
			{
				MOB existM = CMLib.players().getPlayer(incomingM.Name());
				if(existM == null)
					existM = CMLib.players().getLoadPlayer(incomingM.Name());
				if(existM != null)
				{
					final PlayerStats.IMudTransferData ex =
						(existM.playerStats() != null) ? existM.playerStats().getIMudTransferData() : null;
					if((ex != null) 
					&& (!ex.isLocal)
					&& (ex.host != null) 
					&& (ex.host.equalsIgnoreCase(srcHost))
					&& (ex.port == srcPort))
					{
						final Session existS = existM.session();
						if((existS != null) && (existS != S))
						{
							existS.setMob(null);
							existM.setSession(null);
							existS.stopSession(true,false,false, false);
						}
						CMLib.players().mergePlayer(incomingM, existM);
						incomingM = existM;
					}
					else
					{
						S.println(L("A player named '@x1' already exists here.  Transfer rejected.", incomingM.Name()));
						S.logout(false);
						return null;
					}
				}
				else
				{
					// record exists in the DB but nothing loadable; treat as a collision
					S.println(L("A player named '@x1' already exists here.  Transfer rejected.", incomingM.Name()));
					S.logout(false);
					return null;
				}
			}
			incomingM.playerStats().setIMudTransferData(
				new PlayerStats.IMudTransferData(srcHost, srcPort, System.currentTimeMillis(), false));
			final MOB alreadyHere = CMLib.players().getPlayer(incomingM.Name());
			if((alreadyHere != null) && (alreadyHere != incomingM))
			{
				alreadyHere.playerStats().setIMudTransferData(
					new PlayerStats.IMudTransferData(srcHost, srcPort, System.currentTimeMillis(), false));
				CMLib.players().mergePlayer(incomingM, alreadyHere);
				final MOB holder = alreadyHere;
				final Room holderR = aboardRoom(
						CMLib.map().getArrivalRoom(srcHost, srcPort, originRoom), obj);
				if((holderR != null) && (holder.session() != null))
				{
					holder.setStartRoom(holderR);
					holder.setLocation(holderR);
				}
				linkArrival(holderR, holder, srcHost, srcPort, obj, false);
				return holder;
			}
			CMLib.players().addPlayer(incomingM);
			final Room R = aboardRoom(
					CMLib.map().getArrivalRoom(srcHost, srcPort, originRoom), obj);
			if(R != null)
			{
				Log.debugOut("MPCP/Foreign", "INCOMING branch: mob=" + incomingM.Name() + " R=" + ((R==null)?"null":R.roomID()) + " loc=" + ((incomingM.location()==null)?"null":incomingM.location().roomID()) + " start=" + ((incomingM.getStartRoom()==null)?"null":incomingM.getStartRoom().roomID()));
				incomingM.setStartRoom(R);
				incomingM.setLocation(R);
			}
			final PlayerAccount acct = (PlayerAccount)CMClass.getCommon("DefaultPlayerAccount");
			acct.setAccountName("foreign@" + srcHost + ":" + srcPort + "/" + incomingM.Name());
			incomingM.playerStats().setAccount(acct);
			linkArrival(R, incomingM, srcHost, srcPort, obj, false);
			CMLib.players().savePlayer(incomingM);

			return incomingM;
		}
		catch(final MiniJSON.MJSONException e)
		{
			S.println(L("Your transfer could not be completed."));
			S.logout(false);
			return null;
		}

	}

	private void restoreMPCPSessionStats(final Session S, final MiniJSON.JSONObject obj)
	{
		final int wasMccpCode = S.getClientTelnetMode(Session.TELNET_COMPRESS2) ? Session.TELNET_COMPRESS2
				: S.getClientTelnetMode(Session.TELNET_COMPRESS) ? Session.TELNET_COMPRESS
				: -1;
		for(final String key : S.getStatCodes())
		{
			if(obj.containsKey(key.toLowerCase()))
			{
				try
				{
					S.setStat(key, obj.get(key.toLowerCase()).toString());
				}
				catch(final Exception e)
				{
					Log.debugOut("MPCP","Unable to restore session stat '"+key+"': "+e.getMessage());
				}
			}
		}
		final int isMccpCode = S.getClientTelnetMode(Session.TELNET_COMPRESS2) ? Session.TELNET_COMPRESS2
				: S.getClientTelnetMode(Session.TELNET_COMPRESS) ? Session.TELNET_COMPRESS
				: -1;
		if((isMccpCode>0) && (wasMccpCode<0))
			S.setClientTelnetMode(isMccpCode, false);
	}

	private MOB processMPCPSessionSwap(final Session S, final MiniJSON.JSONObject obj)
	{
		if(S != null)
			mpcpSwapInfos.put(S, obj);
		try
		{
			final String name = CMStrings.capitalizeAndLower(obj.getCheckedString("mobname"));
			final String srcHost = obj.getCheckedString("source_ip");
			final int srcPort = (obj.containsKey("source_port")) ? (int)obj.getCheckedLong("source_port").longValue() : -1;
			MOB xferM = null;
			for(final Enumeration<CMLibrary> e=CMLib.libraries(CMLib.Library.SESSIONS);e.hasMoreElements();)
			{
				final SessionsList sessList=(SessionsList)e.nextElement();
				for(final Session S2 : sessList.allIterable())
				{
					final MOB M=S2.mob();
					if((M!=null)
					&&(S2!=S)
					&&(M.playerStats()!=null)
					&&(M.Name().equalsIgnoreCase(name))
					&&(CMLib.flags().isInTheGame(M,true)))
					{
						final PlayerStats.IMudTransferData fx=M.playerStats().getIMudTransferData();
						if((fx!=null)&&(!fx.isLocal)
						&&(fx.host!=null)&&(fx.host.equalsIgnoreCase(srcHost))
						&&(fx.port==srcPort))
						{
							xferM=M;
							break;
						}
					}
				}
				if(xferM != null)
					break;
			}
			if((xferM == null)&&(S!=null))
			{
				S.println(L("Your home mud redirected you here, but your character is no longer active on that mud."));
				sendMPCPSwapResult(S, false, "character is no longer active on this mud");
				S.logout(false);
				return null;
			}
			Log.sysOut("MPCP/Swap","Adopting live mob for "+name+" swapped from "+srcHost+":"+srcPort);
			return xferM;
		}
		catch(final MiniJSON.MJSONException e)
		{
			if(S!=null)
			{
				S.println(L("Your session swap could not be completed."));
				try
				{
					sendMPCPSwapResult(S, false, "swap packet was malformed");
				}
				catch(final Exception e2)
				{
				}
				S.logout(false);
			}
			return null;
		}
	}

	@Override
	public void sendMPCPSwapResult(final Session S, final boolean ok, final String reason)
	{
		if(S==null)
			return;
		final MiniJSON.JSONObject obj=mpcpSwapInfos.remove(S);
		if((obj==null)||(!S.getClientTelnetMode(Session.TELNET_MPCP)))
			return;
		try
		{
			final String mobname=obj.containsKey("mobname") ? obj.getCheckedString("mobname") : "";
			final String sourceHost=obj.containsKey("source_ip") ? obj.getCheckedString("source_ip") : "";
			final int sourcePort=obj.containsKey("source_port") ? (int)obj.getCheckedLong("source_port").longValue() : -1;
			if((mobname.length()==0)||(sourceHost.length()==0)||(sourcePort<=0))
			{
				Log.errOut("MPCP/Swap","Unable to report swap result for '"+mobname+"'; source address missing.");
				return;
			}
			final MiniJSON.JSONObject payload=new MiniJSON.JSONObject();
			payload.put("swap_result", mobname);
			if(obj.containsKey("redirect_id"))
				payload.put("redirect_id", obj.getCheckedString("redirect_id"));
			payload.put("ok", Boolean.valueOf(ok));
			if((reason!=null)&&(reason.length()>0))
				payload.put("reason", reason);
			final String payloadStr=payload.toString();
			final MiniJSON.JSONObject doc=new MiniJSON.JSONObject();
			doc.put("target_host", sourceHost);
			doc.put("target_port", Long.valueOf(sourcePort));
			doc.put("payload", payloadStr);
			S.sendInlineCommand(InProto.MPCP, "Forward", doc.toString());
			Log.sysOut("MPCP/Swap","Reported "+(ok?"success":"failure")+" for '"+mobname+"' to "+sourceHost+":"+sourcePort);
		}
		catch(final MiniJSON.MJSONException e)
		{
			Log.errOut("MPCP/Swap","Unable to report swap result: "+e.getMessage());
		}
	}

	private static String dbID(final Environmental E)
	{
		if(E instanceof DBIdentifiable)
		{
			final String id = ((DBIdentifiable)E).databaseID();
			if((id != null) && (id.length() > 0))
				return id;
		}
		return "";
	}

	/**
	 * Says who a player was following and what she was riding, by name and
	 * by the id the other mud will know them by.  It is only ever a claim
	 * about her own ties: whoever she is tied to says the same thing about
	 * themselves when they arrive, so nothing has to be guessed from one
	 * side alone.
	 *
	 * @param doc the transfer record being written
	 * @param mob the player who is leaving
	 * @param host the mud she is going to
	 * @param port the port she is going to
	 */
	private void writeForeignTies(final MiniJSON.JSONObject doc, final MOB mob, final String host, final int port)
	{
		doc.put("foreign_id", transferID(mob, host, port));
		doc.put("foreign_dbid", dbID(mob));
		putMountTie(doc, mob, host, port);
		try
		{
			putAboardTie(doc, mob, host, port);
		}
		catch(final MiniJSON.MJSONException e)
		{
			Log.errOut("MPCP/Foreign", e);
		}
		final Followable<?> leader = mob.amFollowing();
		if(leader instanceof Environmental)
		{
			doc.put("foreign_follow", ((Environmental)leader).Name());
			doc.put("foreign_follow_id", transferID((Environmental)leader, host, port));
		}
	}

	private boolean sendMPCPTransfer(final Session sess, final MOB mob, final Pair<String, Integer> target, final String task)
	{
		if((sess == null) || (mob == null) || (target == null)
		|| (!sess.getClientTelnetMode(Session.TELNET_MPCP)))
			return false;
		sendMPCPSessionInfo(sess);
		final String xml = B64Encoder.B64encodeAndCompressString(
				playerTransferXML(mob));
		final Room originR = mob.location();
		final String originRoomID = (originR != null) ? originR.roomID() : "";
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		doc.put("task", task);
		doc.put("mobname", mob.Name());
		doc.put("target_host", target.first.toString());
		doc.put("target_port", Long.valueOf(target.second.intValue()));
		doc.put("origin_room", originRoomID);
		writeForeignTies(doc, mob, target.first.toString(), target.second.intValue());
		sendMPCPChunks(sess, "Transfer", "mob_xml", xml, doc);
		return true;
	}

	private void sendMPCPOffer(final Session sess, final MOB mob, final Pair<String, Integer> target)
	{
		if((sess == null) || (mob == null) || (target == null)
		|| (!sess.getClientTelnetMode(Session.TELNET_MPCP)))
			return;
		final String name = mob.Name();
		final String offerKey = CMStrings.capitalizeAndLower(name);
		final String offerId = UUID.randomUUID().toString();
		final Triad<Session, Pair<String, Integer>, String> state =
				new Triad<Session, Pair<String, Integer>, String>(sess, target, offerId);
		if(mpcpOffers.putIfAbsent(offerKey, state) != null)
		{
			Log.warnOut("MPCP/Offer", "Offer for '"+name+"' is already in progress; ignoring duplicate offer.");
			if(sess != null)
				sess.println(L("\n\rA transfer request for @x1 is already in progress.  Please wait.", name));
			return;
		}
		CMLib.threads().scheduleRunnable(new Runnable()
		{
			@Override
			public void run()
			{
				final Triad<Session, Pair<String, Integer>, String> stale = mpcpOffers.get(offerKey);
				if((stale == null) || (!offerId.equals(stale.third)))
					return; // verdict already arrived, or state was replaced
				if(!mpcpOffers.remove(offerKey, stale))
					return;
				Log.errOut("MPCP/Offer", "Offer for '"+name+"' ("+offerId+") timed out waiting for "
						+ target.first+":"+target.second);
			}
		}, MPCP_OFFER_TIMEOUT_MS);
		final MiniJSON.JSONObject offerDoc = new MiniJSON.JSONObject();
		offerDoc.put("mpcp_offer", Boolean.TRUE);
		offerDoc.put("offer_id", offerId);
		offerDoc.put("mobname", name);
		final Room originR = mob.location();
		offerDoc.put("origin_room", (originR != null) ? originR.roomID() : "");
		writeForeignTies(offerDoc, mob, target.first.toString(), target.second.intValue());
		offerDoc.put("mob_xml", B64Encoder.B64encodeAndCompressString(
				playerTransferXML(mob)));
		final String offerJson = offerDoc.toString();
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		doc.put("target_host", target.first.toString());
		doc.put("target_port", Long.valueOf(target.second.intValue()));
		sendMPCPChunks(sess, "Forward", "payload", offerJson, doc);
	}

	/**
	 * Handles an offer forwarded from another mud: validates whether the
	 * player could be accepted here, and replies with a verdict over the
	 * same forwarded channel.  The player is not added here; the follow-up
	 * transfer carries them in.
	 */
	private void processMPCPOffer(final Session S, final MiniJSON.JSONObject offer, final String srcHost, final int srcPort)
	{
		try
		{
			String offerId = "";
			String name = "";
			boolean ok = false;
			String reason = "";
			try
			{
				offerId = offer.containsKey("offer_id") ? offer.getCheckedString("offer_id") : "";
				name = offer.containsKey("mobname") ? offer.getCheckedString("mobname") : "";
				final String xml = offer.getCheckedString("mob_xml");
				if((xml == null) || (xml.length() == 0))
					reason = "missing player data";
				else
				{
					final List<MOB> mobs = new ArrayList<MOB>(1);
					CMLib.coffeeMaker().addPlayersAndAccountsFromXML(
						B64Encoder.B64decodeAndDecompressString(xml), null, mobs, null);
					if(mobs.size() == 0)
						reason = "player data produced no player";
					else
					{
						final MOB incomM = mobs.get(0);
						if(CMLib.players().playerExists(incomM.Name()))
						{
							MOB existM = CMLib.players().getPlayer(incomM.Name());
							if(existM == null)
								existM = CMLib.players().getLoadPlayer(incomM.Name());
							final PlayerStats.IMudTransferData ex =
								((existM != null) && (existM.playerStats() != null))
									? existM.playerStats().getIMudTransferData() : null;
							if((existM == null)
							|| (ex == null)
							|| ex.isLocal
							|| (ex.host == null) 
							|| (!ex.host.equalsIgnoreCase(srcHost))
							|| (ex.port != srcPort))
								reason = "a player named '"+incomM.Name()+"' already exists here";
							else
								ok = true;
						}
						else
							ok = true;
						CMLib.players().mergePlayer(incomM, null);
					}
				}
			}
			catch(final Exception e)
			{
				Log.errOut("MPCP/Offer", "Offer parse failure: "+e.getMessage());
				reason = "bad player data";
			}
			sendMPCPOfferResponse(S, srcHost, srcPort, offerId, name, ok, reason);
			if(!ok)
				Log.errOut("MPCP/Offer", "Offer for '"+name+"' from "+srcHost+":"+srcPort+" REJECTED: "+reason);
		}
		catch(final Exception e)
		{
			Log.errOut("MPCP/Offer", e);
		}
	}

	/**
	 * Sends an offer verdict back to the offering mud over the forwarded
	 * channel the offer arrived on.
	 */
	private void sendMPCPOfferResponse(final Session S, final String targetHost, final int targetPort,
			final String offerId, final String mobname, final boolean ok, final String reason)
	{
		if(S == null)
			return;
		final MiniJSON.JSONObject response = new MiniJSON.JSONObject();
		response.put("mpcp_offer_response", Boolean.TRUE);
		response.put("offer_id", offerId);
		response.put("mobname", mobname);
		response.put("ok", Boolean.valueOf(ok));
		if((reason != null) && (reason.length() > 0))
			response.put("reason", reason);
		final String responseJson = response.toString();
		final MiniJSON.JSONObject doc = new MiniJSON.JSONObject();
		doc.put("target_host", targetHost);
		doc.put("target_port", Long.valueOf(targetPort));
		sendMPCPChunks(S, "Forward", "payload", responseJson, doc);
	}

	/**
	 * Handles an offer verdict that arrived from another mud: on success,
	 * records the transfer and asks the proxy to move the connection; on
	 * failure, tells the player and leaves them where they are.
	 */
	private void processMPCPOfferResponse(final Session S, final MiniJSON.JSONObject obj)
	{
		try
		{
			String name = "";
			String offerId = "";
			boolean ok = false;
			String reason = "";
			try
			{
				name = obj.containsKey("mobname") ? obj.getCheckedString("mobname") : "";
				offerId = obj.containsKey("offer_id") ? obj.getCheckedString("offer_id") : "";
				ok = obj.containsKey("ok") && obj.getCheckedBoolean("ok").booleanValue();
				reason = obj.containsKey("reason") ? obj.getCheckedString("reason") : "";
			}
			catch(final MiniJSON.MJSONException e)
			{
				Log.errOut("MPCP/Status", "Malformed offer response: "+e.getMessage());
				return;
			}
			final String offerKey = CMStrings.capitalizeAndLower(name);
			final Triad<Session, Pair<String, Integer>, String> state = mpcpOffers.get(offerKey);
			if(state == null)
			{
				Log.errOut("MPCP/Status", "Unexpected offer response for '"+name+"' (no in-home offer).");
				return;
			}
			if((offerId.length() > 0) && (state.third != null) && (!offerId.equals(state.third)))
			{
				Log.errOut("MPCP/Status", "Offer response id mismatch for '"+name+"'.");
				return;
			}
			if(!mpcpOffers.remove(offerKey, state))
				return;
			final Pair<String, Integer> tP = state.second;
			final Session sess = state.first;
			if(ok)
			{
				if(sess==null)
					return;
				final MOB mob = sess.mob();
				if((mob == null) || (mob.playerStats() == null))
					return;
				mob.playerStats().setIMudTransferData(
					new PlayerStats.IMudTransferData(tP.first, tP.second.intValue(), System.currentTimeMillis(), true));
				CMLib.database().DBUpdatePlayer(mob);
				sendMPCPTransfer(sess, mob, tP, MPCPSessionTask.TRANSFER.name().toLowerCase());
				sess.stopSession(false, true, true, false);
			}
			else
			{
				final String r = reason.length() == 0 ? "target did not accept the transfer" : reason;
				Log.errOut("MPCP/Status", "Transfer of '"+name+"' to "+tP.first+":"+tP.second+" failed: "+r);
			}
		}
		catch(final Exception e)
		{
			Log.errOut("MPCP/Status", e);
		}
	}

	private void processMPCPSwapResult(final MiniJSON.JSONObject obj)
	{
		try
		{
			final String name=obj.containsKey("swap_result") ? obj.getCheckedString("swap_result") : "";
			final String redirectId=obj.containsKey("redirect_id") ? obj.getCheckedString("redirect_id") : "";
			final boolean ok=obj.containsKey("ok") && obj.getCheckedBoolean("ok").booleanValue();
			final String reason=obj.containsKey("reason") ? obj.getCheckedString("reason") : "";
			if(redirectId.length()==0)
			{
				Log.errOut("MPCP/Swap","Swap result for '"+name+"' had no redirect id.");
				return;
			}
			Session tgtS=null;
			Triad<String,MOB,Long> wait=null;
			synchronized(mpcpSessionSwaps)
			{
				final Iterator<Entry<Session, Triad<String,MOB,Long>>> i=mpcpSessionSwaps.entrySet().iterator();
				while(i.hasNext())
				{
					final Entry<Session, Triad<String,MOB,Long>> e=i.next();
					if(redirectId.equals(e.getValue().first))
					{
						tgtS=e.getKey();
						wait=e.getValue();
						i.remove();
						break;
					}
				}
			}
			if((tgtS == null)||(wait == null))
			{
				final MOB lostM = (name.length()>0) ? CMLib.players().getPlayer(name) : null;
				if((lostM != null)&&(lostM.playerStats()!=null)&&(lostM.playerStats().getIMudTransferData()!=null))
				{
					Log.debugOut("Recording lost mob "+name);
					lostM.playerStats().setIMudTransferData(null);
					CMLib.players().savePlayer(lostM);
				}
				return;
			}
			if(!ok)
				Log.errOut("MPCP/Swap","Target reported failure for '"+name+((reason.length()>0)?(": "+reason):""));
			if((System.currentTimeMillis()-wait.third.longValue())>MPCP_SWAP_TIMEOUT_MS)
				Log.errOut("MPCP/Swap","Swap result for '"+name+"' arrived late; resolving as reported: "+ok);
			final MOB mob = wait.second;
			if((mob != null)&&(mob.playerStats()!=null)&&(mob.playerStats().getIMudTransferData()!=null))
			{
				mob.playerStats().setIMudTransferData(null);
				CMLib.players().savePlayer(mob);
			}
			if(ok && (tgtS!=null) && (tgtS.mob()==null))
				tgtS.stopSession(false, true, true, false);
		}
		catch(final MiniJSON.MJSONException e)
		{
			Log.errOut("MPCP/Swap","Malformed swap result: "+e.getMessage());
		}
	}

	// this is the sound support method.
	// it builds a valid MSP sound code from built-in web server
	// info, and the info provided.
	public String msp(final String soundName, final int volume, final int priority)
	{
		if((soundName==null)||(soundName.length()==0)||CMSecurity.isDisabled(CMSecurity.DisFlag.MSP))
			return "";
		final String mspSoundPath=CMProps.getVar(Str.MSPPATH);
		if(mspSoundPath.length()>0)
			return " !!SOUND("+soundName+" V="+volume+" P="+priority+" U="+mspSoundPath+") ";
		return " !!SOUND("+soundName+" V="+volume+" P="+priority+") ";
	}

	private enum McpParseStartState
	{
		START,
		IN_COMMAND,
		FINISH_COMMAND,
		IN_MCPKEY,
		FINISH_MCPKEY,
		IN_KEY,
		FINISH_IN_KEY,
		FINISH_KEY,
		IN_VAL,
		IN_QUOTEVAL,
		FINISH_VAL
	}

	/**
	 * Enumeration of all support GMCP commands
	 *
	 * @author Bo Zimmerman
	 *
	 */
	public enum GMCPCommand
	{
		core_hello,
		core_supports_set,
		core_supports_add,
		core_supports_remove,
		core_keepalive,
		core_ping,
		core_goodbye,
		char_login,
		char_vitals,
		char_statusvars,
		char_status,
		char_base,
		char_maxstats,
		char_worth,
		char_items_inv, // means they want updates, dude
		char_items_contents,
		char_skills_get,
		char_effects_get,
		char_login_credentials,
		group,
		room_info, // means they want room.wrongdir and room.enter and room.leave
		room_exits,
		room_items_inv,
		room_items_contents,
		room_mobiles,
		room_players,
		comm_channel,
		comm_channel_players,
		ire_composer_setbuffer,
		request_exits,
		request_room,
		request_area,
		request_char,
		request_sectors,
		request_group,
		request_quest,
		rawcolor,
		request,
		maplevel,
		client,
		client_version,
		external_discord_hello,
		msdp
	}

	protected static String MCP_KEYSENT_KEY()
	{
		return "_CMMCP_KEYSENT";
	}

	protected static String MCP_COMMAND_KEY()
	{
		return "_CMMCP_COMMAND";
	}

	protected static String MCP_DATA_TAG()
	{
		return "_data-tag";
	}


	@Override
	public void propertiesLoaded()
	{
		this.llmModels.clear();
		llmClassLoader = null;
	}

	protected boolean containsMcpStarTag(final Map<String,String> keyValuePairs)
	{
		for(final String k : keyValuePairs.keySet())
		{
			if(k.endsWith("*"))
			{
				return true;
			}
		}
		return false;
	}

	protected boolean parseMcpStart(final String s, final boolean[] exec, final Map<String,String> keyValuePairs)
	{
		McpParseStartState state = McpParseStartState.START;
		String lastKey = "";
		int startIndex = 0;
		for(int i=0;i<s.length();i++)
		{
			final char c=s.charAt(i);
			switch(state)
			{
			case FINISH_COMMAND:
				if(!Character.isWhitespace(c))
				{
					startIndex=i;
					state=McpParseStartState.IN_MCPKEY;
				}
				else
				{
					Log.errOut("Invalid MCP "+state.toString()+": "+c+": "+s);
					return false;
				}
				break;
			case FINISH_KEY:
				if(Character.isWhitespace(c))
				{
					keyValuePairs.put(lastKey, "");
					state = McpParseStartState.FINISH_VAL;
				}
				else
				{
					if(c=='\"')
					{
						startIndex = i+1;
						state = McpParseStartState.IN_QUOTEVAL;
					}
					else
					{
						startIndex = i;
						state = McpParseStartState.IN_VAL;
					}
				}
				break;
			case FINISH_MCPKEY:
				if(!Character.isWhitespace(c))
				{
					startIndex = i;
					state = McpParseStartState.IN_KEY;
				}
				exec[0]=true;
				break;
			case FINISH_VAL:
				if(!Character.isWhitespace(c))
				{
					startIndex = i;
					state = McpParseStartState.IN_KEY;
				}
				break;
			case IN_COMMAND:
				if(Character.isWhitespace(c))
				{
					keyValuePairs.put(MCP_COMMAND_KEY(), s.substring(startIndex,i));
					if(s.substring(startIndex,i).equalsIgnoreCase("mcp"))
						state = McpParseStartState.FINISH_MCPKEY;
					else
						state = McpParseStartState.FINISH_COMMAND;
				}
				break;
			case FINISH_IN_KEY:
				if(!Character.isWhitespace(c))
				{
					Log.errOut("Invalid MCP "+state.toString()+": "+c+": "+s);
					return false;
				}
				else
				{
					state = McpParseStartState.FINISH_KEY;
				}
				break;
			case IN_KEY:
				if(Character.isWhitespace(c))
				{
					Log.errOut("Invalid MCP "+state.toString()+": "+c+": "+s);
					return false;
				}
				else
				if(c==':')
				{
					lastKey = s.substring(startIndex,i);
					if(lastKey.trim().endsWith("*"))
					{
						exec[0]=false;
					}
					state = McpParseStartState.FINISH_IN_KEY;
				}
				break;
			case IN_MCPKEY:
				if(Character.isWhitespace(c))
				{
					keyValuePairs.put(MCP_KEYSENT_KEY(), s.substring(startIndex,i));
					state = McpParseStartState.FINISH_MCPKEY;
				}
				break;
			case IN_QUOTEVAL:
				if((c=='\"')&&(s.charAt(i-1)!='\\'))
				{
					keyValuePairs.put(lastKey, s.substring(startIndex,i));
					state = McpParseStartState.FINISH_VAL;
				}
				break;
			case IN_VAL:
				if(Character.isWhitespace(c))
				{
					keyValuePairs.put(lastKey, s.substring(startIndex,i));
					state = McpParseStartState.FINISH_VAL;
				}
				break;
			case START:
				if(!Character.isWhitespace(c))
				{
					startIndex=i;
					state=McpParseStartState.IN_COMMAND;
				}
				else
				{
					Log.errOut("Invalid MCP "+state.toString()+": "+c+": "+s);
					return false;
				}
				break;
			}
		}
		switch(state)
		{
		case IN_VAL:
			keyValuePairs.put(lastKey, s.substring(startIndex));
			break;
		case FINISH_KEY:
			keyValuePairs.put(lastKey, "");
			break;
		case IN_MCPKEY:
			keyValuePairs.put(MCP_KEYSENT_KEY(), s.substring(startIndex));
			exec[0]=true;
			break;
		default:
			Log.errOut("Invalid MCP END "+state.toString()+": " + s);
			return false;
		}
		if((!keyValuePairs.containsKey(MCP_COMMAND_KEY()))
		||((!keyValuePairs.get(MCP_COMMAND_KEY()).equalsIgnoreCase("mcp"))
			&&(!keyValuePairs.containsKey(MCP_KEYSENT_KEY()))))
		{
			Log.errOut("Invalid MCP -- missing Command or Key: " + s);
			return false;
		}
		if((!exec[0]) && (!keyValuePairs.containsKey(MCP_DATA_TAG())))
		{
			Log.errOut("Missing MCP Data Tag: " + s);
			return false;
		}
		if((!exec[0]) && (!containsMcpStarTag(keyValuePairs)))
		{
			Log.errOut("Missing MCP Star Tag: " + s);
			return false;
		}
		return true;
	}

	private enum McpParseContState
	{
		START,
		IN_CONTMCPKEY,
		FINISH_CONTMCPKEY,
		IN_CONTKEY,
		FINISH_IN_CONTKEY,
		FINISH_CONTKEY,
		IN_LINE
	}

	protected boolean parseMcpCont(final String s, final boolean[] exec, final Map<String,String> keyValuePairs)
	{
		McpParseContState state = McpParseContState.START;
		String lastKey = "";
		int startIndex = 0;
		exec[0] = false; // never end on a continue tag
		for(int i=1;i<s.length();i++)
		{
			final char c=s.charAt(i);
			switch(state)
			{
			case FINISH_CONTKEY:
				startIndex = i;
				state = McpParseContState.IN_LINE;
				break;
			case FINISH_CONTMCPKEY:
				if(!Character.isWhitespace(c))
				{
					startIndex = i;
					state = McpParseContState.IN_CONTKEY;
				}
				break;
			case IN_CONTKEY:
				if(Character.isWhitespace(c))
				{
					Log.errOut("Invalid MCPC "+state.toString()+": "+c+": "+s);
					return false;
				}
				else
				if(c==':')
				{
					lastKey = s.substring(startIndex,i);
					if(!keyValuePairs.containsKey(lastKey+"*"))
					{
						Log.errOut("Unknown CONT KEY: "+lastKey+": "+state.toString()+": "+c+": "+s);
						return false;
					}
					state = McpParseContState.FINISH_IN_CONTKEY;
				}
				break;
			case FINISH_IN_CONTKEY:
				if(!Character.isWhitespace(c))
				{
					Log.errOut("Unknown/Invalid/Bad MCP: "+state.toString()+": "+c+": "+s);
					return false;
				}
				state = McpParseContState.FINISH_CONTKEY;
				break;
			case IN_CONTMCPKEY:
				if(Character.isWhitespace(c))
				{
					if((!keyValuePairs.containsKey(MCP_DATA_TAG()))
					||(!s.substring(startIndex,i).equals(keyValuePairs.get(MCP_DATA_TAG()))))
					{
						Log.errOut("Unknown/Invalid CONT MCP KEY: "+s.substring(startIndex,i)+": "+state.toString()+": "+c+": "+s);
						return false;
					}
					state = McpParseContState.FINISH_CONTMCPKEY;
				}
				break;
			case START:
				if(!Character.isWhitespace(c))
				{
					startIndex=i;
					state=McpParseContState.IN_CONTMCPKEY;
				}
				break;
			case IN_LINE:
				break;
			default:
				break;
			}
		}
		switch(state)
		{
		case IN_LINE:
			if(keyValuePairs.containsKey(lastKey))
				keyValuePairs.put(lastKey, keyValuePairs.get(lastKey)+"\n\r"+s.substring(startIndex));
			else
				keyValuePairs.put(lastKey, s.substring(startIndex));
			break;
		case FINISH_IN_CONTKEY:
		case FINISH_CONTKEY:
			if(keyValuePairs.containsKey(lastKey))
				keyValuePairs.put(lastKey, keyValuePairs.get(lastKey)+"\n\r");
			else
				keyValuePairs.put(lastKey, "");
			break;
		default:
			Log.errOut("Invalid MCP CONT "+state.toString()+": " + s);
			return false;
		}
		return true;
	}

	protected boolean parseMcpEnd(final String s, final boolean[] exec, final Map<String,String> keyValuePairs)
	{
		final String endKey = s.substring(1).trim();
		if((!keyValuePairs.containsKey(MCP_COMMAND_KEY()))
		||((!keyValuePairs.get(MCP_COMMAND_KEY()).equalsIgnoreCase("mcp"))
			&&(!endKey.equalsIgnoreCase(keyValuePairs.get(MCP_DATA_TAG())))))
		{
			Log.errOut("Unknown/Invalid CONT MCP KEY: "+endKey+": "+s);
			return false;
		}
		exec[0] = true;
		return true;
	}

	@Override
	@SuppressWarnings("unchecked")
	public boolean mcp(final Session session, final StringBuilder str, final String[] mcpKey,
					   final Map<String,float[]> clientSupported, final Map<String,String> keyValuePairs)
	{
		Map<String,MCPPackage> mcpPackages = (Map<String,MCPPackage>)Resources.getResource("MCP_COMPILED_PACKAGES");
		if(mcpPackages == null)
		{
			synchronized(this)
			{
				mcpPackages = (Map<String,MCPPackage>)Resources.getResource("MCP_COMPILED_PACKAGES");
				if(mcpPackages == null)
				{
					mcpPackages = new Hashtable<String,MCPPackage>();
					final List<MCPPackage> pkgs = new ArrayList<MCPPackage>();
					if(CMClass.loadObjectListToObj(pkgs, "com/planet_ink/coffee_mud/Libraries/mcppkgs/", 
							CMProps.instance().getStr("MCPPACKAGES"), 
							"com.planet_ink.coffee_mud.Libraries.interfaces.ProtocolLibrary$MCPPackage"))
					{
						for(final MCPPackage pkg : pkgs )
						{
							mcpPackages.put(pkg.packageName(), pkg);
						}
					}
					Resources.submitResource("MCP_COMPILED_PACKAGES", mcpPackages);
				}
			}
		}

		final String s = str.substring(3).trim();
		final boolean[] execute = new boolean[1];
		if(s.length()==0)
			return false;
		if(s.charAt(0)=='*')
		{
			if(!parseMcpCont(s,execute,keyValuePairs))
			{
				return false;
			}
		}
		else
		if(s.charAt(0)==':')
		{
			if(!parseMcpEnd(s,execute,keyValuePairs))
			{
				return false;
			}
		}
		else
		{
			if(!parseMcpStart(s,execute,keyValuePairs))
			{
				return false;
			}
		}
		if(execute[0])
		{
			if((!keyValuePairs.containsKey(MCP_COMMAND_KEY()))
			||((!keyValuePairs.get(MCP_COMMAND_KEY()).equals("mcp"))
				&&(!keyValuePairs.containsKey(MCP_KEYSENT_KEY()))))
			{
				Log.errOut("Invalid MCP PROCESS -- no command or key sent: " + s);
				return false;
			}
			final String pkgCmd = keyValuePairs.get(MCP_COMMAND_KEY());
			final String keySent = keyValuePairs.get(MCP_KEYSENT_KEY());
			if((keySent != null)&&(mcpKey[0]!=null)&&(!keySent.equals(mcpKey[0])))
			{
				Log.errOut("Invalid MCP PROCESS -- invalid key sent: " + keySent+": "+mcpKey[0]+": "+s);
				return false;
			}
			else
			if(pkgCmd.equals("mcp"))
			{
				if(keyValuePairs.containsKey("authentication-key"))
				{
					mcpKey[0] = keyValuePairs.get("authentication-key");
				}
				else
				{
					Log.errOut("Invalid MCP PROCESS -- NO key Sent: "+s);
					return false;
				}
				for(final String commandKey : mcpPackages.keySet())
				{
					final MCPPackage pkg = mcpPackages.get(commandKey);
					session.rawPrintln("#$#mcp-negotiate-can "+mcpKey[0]+" package: "+pkg.packageName()+" min-version: "+pkg.minVersion()+" max-version: "+pkg.maxVersion());
				}
				session.rawPrintln("#$#mcp-negotiate-end "+mcpKey[0]);
			}
			else
			{
				MCPPackage pkg = mcpPackages.get(pkgCmd);
				if(pkg == null)
				{
					for(final String commandKey : mcpPackages.keySet())
					{
						if(pkgCmd.startsWith(commandKey+"-"))
						{
							pkg = mcpPackages.get(commandKey);
							break;
						}
					}
				}
				if(pkg != null)
				{
					pkg.executePackage(session, pkgCmd, clientSupported, keyValuePairs);
				}
			}
			keyValuePairs.clear();
		}
		return true;
	}

	@Override
	public String[] mxpImagePath(String fileName)
	{
		if((fileName==null)||(fileName.trim().length()==0))
			return new String[]{"",""};
		final String mxpImagePath=CMProps.getVar(Str.MXPIMAGEPATH);
		if((mxpImagePath.length()==0)
		||(CMSecurity.isDisabled(CMSecurity.DisFlag.MXP)))
			return new String[]{"",""};
		int x=fileName.lastIndexOf('=');
		String preFilename="";
		if(x>=0)
		{
			preFilename=fileName.substring(0,x+1);
			fileName=fileName.substring(x+1);
		}
		x=fileName.lastIndexOf('/');
		if(x>=0)
		{
			preFilename+=fileName.substring(0,x+1);
			fileName=fileName.substring(x+1);
		}
		if(mxpImagePath.endsWith("/"))
			return new String[]{mxpImagePath+preFilename,fileName};
		return new String[]{mxpImagePath+"/"+preFilename,fileName};
	}

	@Override
	public String mxpImage(final Environmental E, final String parms)
	{
		if((CMProps.getVar(Str.MXPIMAGEPATH).length()==0)
		||(CMSecurity.isDisabled(CMSecurity.DisFlag.MXP)))
			return "";
		final String image=E.image();
		if(image.length()==0)
			return "";
		final String[] fixedFilenames=mxpImagePath(image);
		if(fixedFilenames[0].length()==0)
			return "";
		return "^<IMAGE '"+fixedFilenames[1]+"' URL=\""+fixedFilenames[0]+"\" "+parms+"^>^N";
	}

	@Override
	public String mxpImage(final Environmental E, final String parms, final String pre, final String post)
	{
		if((CMProps.getVar(Str.MXPIMAGEPATH).length()==0)
		||(CMSecurity.isDisabled(CMSecurity.DisFlag.MXP)))
			return "";
		final String image=E.image();
		if(image.length()==0)
			return "";
		final String[] fixedFilenames=mxpImagePath(image);
		if(fixedFilenames[0].length()==0)
			return "";
		return pre+"^<IMAGE '"+fixedFilenames[1]+"' URL=\""+fixedFilenames[0]+"\" "+parms+"^>^N"+post;
	}

	@SuppressWarnings("unchecked")
	public String getHashedMXPImage(final String key)
	{
		Map<String,String> H=(Map<String,String>)Resources.getResource("MXP_IMAGES");
		if(H==null)
			getDefaultMXPImage(null);
		H=(Map<String,String>)Resources.getResource("MXP_IMAGES");
		if(H==null)
			return "";
		return getHashedMXPImage(H,key);

	}

	@Override
	public String msp(final String soundName, final int priority)
	{
		return msp(soundName,50,CMLib.dice().roll(1,50,priority));
	}

	public String getHashedMXPImage(final Map<String, String> H, final String key)
	{
		if(H==null)
			return "";
		final String s=H.get(key);
		if(s==null)
			return null;
		if(s.trim().length()==0)
			return null;
		if(s.equalsIgnoreCase("NULL"))
			return "";
		return s;
	}

	@Override
	public String getDefaultMXPImage(final CMObject O)
	{
		if((CMProps.getVar(Str.MXPIMAGEPATH).length()==0)
		||(CMSecurity.isDisabled(CMSecurity.DisFlag.MXP)))
			return "";
		@SuppressWarnings("unchecked")
		Map<String,String> H=(Map<String,String>)Resources.getResource("PARSED: mxp_images.ini");
		if(H==null)
		{
			H=new Hashtable<String,String>();
			final List<String> V=Resources.getFileLineVector(new CMFile("resources/mxp_images.ini",null).text());
			if((V!=null)&&(V.size()>0))
			{
				String s=null;
				int x=0;
				for(int v=0;v<V.size();v++)
				{
					s=V.get(v).trim();
					if(s.startsWith("//")||s.startsWith(";"))
						continue;
					x=s.indexOf('=');
					if(x<0)
						continue;
					if(s.substring(x+1).trim().length()>0)
						H.put(s.substring(0,x),s.substring(x+1));
				}
			}
			Resources.submitResource("PARSED: mxp_images.ini",H);
		}
		String image=null;
		if(O instanceof Race)
		{
			image=getHashedMXPImage(H,"RACE_"+O.ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"RACECAT_"+((Race)O).racialCategory().toUpperCase().replace(' ','_'));
			if(image==null)
				image=getHashedMXPImage(H,"RACE_*");
			if(image==null)
				image=getHashedMXPImage(H,"RACECAT_*");
		}
		else
		if(O instanceof MOB)
		{
			final String raceName=((MOB)O).charStats().raceName();
			Race R=null;
			for(final Enumeration<Race> e=CMClass.races();e.hasMoreElements();)
			{
				R=e.nextElement();
				if(raceName.equalsIgnoreCase(R.name()))
					image=getDefaultMXPImage(R);
			}
			if(image==null)
				image=getDefaultMXPImage(((MOB)O).charStats().getMyRace());
		}
		else
		if(O instanceof Room)
		{
			image=getHashedMXPImage(H,"ROOM_"+O.ID().toUpperCase());
			if(image==null)
				if(CMath.bset(((Room)O).domainType(),Room.INDOORS))
					image=getHashedMXPImage(H,"LOCALE_INDOOR_"+Room.DOMAIN_INDOORS_DESCS[((Room)O).domainType()-Room.INDOORS]);
				else
					image=getHashedMXPImage(H,"LOCALE_"+Room.DOMAIN_OUTDOOR_DESCS[((Room)O).domainType()]);
			if(image==null)
				image=getHashedMXPImage(H,"ROOM_*");
			if(image==null)
				image=getHashedMXPImage(H,"LOCALE_*");
		}
		else
		if(O instanceof Exit)
		{
			image=getHashedMXPImage(H,"EXIT_"+O.ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"EXIT_"+((Exit)O).doorName().toUpperCase());
			if(image==null)
				if(((Exit)O).hasADoor())
					image=getHashedMXPImage(H,"EXIT_WITHDOOR");
				else
					image=getHashedMXPImage(H,"EXIT_OPEN");
			if(image==null)
				image=getHashedMXPImage(H,"EXIT_*");
		}
		else
		if(O instanceof Rideable)
		{
			image=getHashedMXPImage(H,"RIDEABLE_"+((Rideable)O).rideBasis().toString());
			if(image==null)
				image=getHashedMXPImage(H,"RIDEABLE_*");
		}
		else
		if(O instanceof Shield)
		{
			image=getHashedMXPImage(H,"SHIELD_"+RawMaterial.Material.findByMask(((Shield)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"SHIELD_*");
		}
		else
		if(O instanceof Coins)
		{
			image=getHashedMXPImage(H,"COINS_"+RawMaterial.CODES.NAME(((Coins)O).material()));
			if(image==null)
				image=getHashedMXPImage(H,"COINS_*");
		}
		else
		if(O instanceof Ammunition)
		{
			image=getHashedMXPImage(H,"AMMO_"+((Ammunition)O).ammunitionType().toUpperCase().replace(' ','_'));
			if(image==null)
				image=getHashedMXPImage(H,"AMMO_*");
		}
		else
		if(O instanceof CagedAnimal)
		{
			final MOB mob=((CagedAnimal)O).unCageMe();
			return getDefaultMXPImage(mob);
		}
		else
		if(O instanceof ClanItem)
		{
			image=getHashedMXPImage(H,"CLAN_"+O.ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"CLAN_"+((ClanItem)O).getClanItemType().toString().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"CLAN_*");
		}
		else
		if(O instanceof DeadBody)
		{
			final Race R=((DeadBody)O).charStats().getMyRace();
			if(R!=null)
			{
				image=getHashedMXPImage(H,"CORPSE_"+R.ID().toUpperCase());
				if(image==null)
					image=getHashedMXPImage(H,"CORPSECAT_"+R.racialCategory().toUpperCase().replace(' ','_'));
			}
			if(image==null)
				image=getHashedMXPImage(H,"CORPSE_*");
			if(image==null)
				image=getHashedMXPImage(H,"CORPSECAT_*");
		}
		else
		if(O instanceof RawMaterial)
		{
			image=getHashedMXPImage(H,"RESOURCE_"+RawMaterial.CODES.NAME(((RawMaterial)O).material()));
			if(image==null)
				image=getHashedMXPImage(H,"RESOURCE_"+RawMaterial.Material.findByMask(((RawMaterial)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"RESOURCE_*");
		}
		else
		if(O instanceof DoorKey)
		{
			image=getHashedMXPImage(H,"KEY_"+RawMaterial.CODES.NAME(((DoorKey)O).material()));
			image=getHashedMXPImage(H,"KEY_"+RawMaterial.Material.findByMask(((DoorKey)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"KEY_*");
		}
		else
		if(O instanceof LandTitle)
			image=getHashedMXPImage(H,"ITEM_LANDTITLE");
		else
		if(O instanceof SpaceShip)
			image=getHashedMXPImage(H,"ITEM_SPACESHIP");
		else
		if(O instanceof MagicDust)
		{
			final List<Ability> V=((MagicDust)O).getSpells();
			if(V.size()>0)
				image=getHashedMXPImage(H,"DUST_"+V.get(0).ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"DUST_*");
		}
		else
		if(O instanceof com.planet_ink.coffee_mud.Items.interfaces.RoomMap)
			image=getHashedMXPImage(H,"ITEM_MAP");
		else
		if(O instanceof MusicalInstrument)
		{
			image=getHashedMXPImage(H,"MUSINSTR_"+((MusicalInstrument)O).getInstrumentTypeName());
			if(image==null)
				image=getHashedMXPImage(H,"MUSINSTR_*");
		}
		else
		if(O instanceof PackagedItems)
			image=getHashedMXPImage(H,"ITEM_PACKAGED");
		else
		if(O instanceof Perfume)
			image=getHashedMXPImage(H,"ITEM_PERFUME");
		else
		if(O instanceof Pill)
		{
			final List<Ability> V=((Pill)O).getSpells();
			if(V.size()>0)
				image=getHashedMXPImage(H,"PILL_"+V.get(0).ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"PILL_*");
		}
		else
		if(O instanceof Potion)
		{
			final List<Ability> V=((Potion)O).getSpells();
			if(V.size()>0)
				image=getHashedMXPImage(H,"POTION_"+V.get(0).ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"POTION_*");
		}
		else
		if(O instanceof Recipes)
			image=getHashedMXPImage(H,"ITEM_RECIPE");
		else
		if(O instanceof Scroll)
		{
			final List<Ability> V=((Scroll)O).getSpells();
			if(V.size()>0)
				image=getHashedMXPImage(H,"SCROLL_"+V.get(0).ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"SCROLL_*");
		}
		else
		if(O instanceof PowerGenerator)
		{
			final String key = "POWERGENERATOR_"+O.ID().toUpperCase();
			if(H.containsKey(key))
				image=getHashedMXPImage(H,"POWERGENERATOR_"+key);
			else
				image=getHashedMXPImage(H,"POWERGENERATOR");
		}
		else
		if(O instanceof PowerSource)
		{
			final String key = "POWERSOURCE_"+O.ID().toUpperCase();
			if(H.containsKey(key))
				image=getHashedMXPImage(H,key);
			else
				image=getHashedMXPImage(H,"POWERSOURCE");
		}
		else
		if(O instanceof ElecPanel)
		{
			final String key = "ELECPANEL_"+O.ID().toUpperCase();
			if(H.containsKey(key))
				image=getHashedMXPImage(H,key);
			else
			if(((ElecPanel) O).panelType()==null)
				image=getHashedMXPImage(H,"ELECPANEL");
			else
			if(H.containsKey(((ElecPanel) O).panelType().toString()))
				image=getHashedMXPImage(H,((ElecPanel) O).panelType().toString());
			else
			if(H.containsKey(((ElecPanel) O).getTechType().toString()))
				image=getHashedMXPImage(H,((ElecPanel) O).getTechType().toString());
			else
				image=getHashedMXPImage(H,"ELECPANEL");
		}
		else
		if(O instanceof TechComponent)
		{
			final String key = "SHIPCOMP_"+O.ID().toUpperCase();
			if(H.containsKey(key))
				image=getHashedMXPImage(H,key);
			else
				image=getHashedMXPImage(H,((TechComponent) O).getTechType().toString());
			if(image==null)
				image=getHashedMXPImage(H,"SHIPCOMP_*");
		}
		else
		if(O instanceof Software)
			image=getHashedMXPImage(H,"ITEM_SOFTWARE");
		else
		if(O instanceof Technical)
		{
			String key;
			key = "TECHNICAL_"+((Technical)O).getTechType().toString();
			if(!H.containsKey(key))
				key = "ELECTRONICS_"+((Technical)O).getTechType().toString();
			if(!H.containsKey(key))
				key = "ELECTRONICS_*";
			image=getHashedMXPImage(H,key);
			if(image==null)
				image=getHashedMXPImage(H,"TECH_*");
		}
		else
		if(O instanceof Armor)
		{
			final Armor A=(Armor)O;
			final long[] bits=
			{Wearable.WORN_TORSO, Wearable.WORN_FEET, Wearable.WORN_LEGS, Wearable.WORN_HANDS, Wearable.WORN_ARMS,
			 Wearable.WORN_HEAD, Wearable.WORN_EARS, Wearable.WORN_EYES, Wearable.WORN_MOUTH, Wearable.WORN_NECK,
			 Wearable.WORN_LEFT_FINGER, Wearable.WORN_LEFT_WRIST, Wearable.WORN_BACK, Wearable.WORN_WAIST,
			 Wearable.WORN_ABOUT_BODY, Wearable.WORN_FLOATING_NEARBY, Wearable.WORN_HELD, Wearable.WORN_WIELD};
			final String[] bitdesc=
			{"TORSO","FEET","LEGS","HANDS","ARMS","HEAD","EARS","EYES","MOUTH",
			 "NECK","FINGERS","WRIST","BACK","WAIST","BODY","FLOATER","HELD","WIELDED"};
			for(int i=0;i<bits.length;i++)
			{
				if(CMath.bset(A.rawProperLocationBitmap(),bits[i]))
				{
					image=getHashedMXPImage(H,"ARMOR_"+bitdesc[i]);
					break;
				}
			}
			if(image==null)
				image=getHashedMXPImage(H,"ARMOR_*");
		}
		else
		if(O instanceof Weapon)
		{
			image=getHashedMXPImage(H,"WEAPON_"+Weapon.CLASS_DESCS[((Weapon)O).weaponClassification()]);
			if(image==null)
				image=getHashedMXPImage(H,"WEAPON_"+Weapon.TYPE_DESCS[((Weapon)O).weaponDamageType()]);
			if(O instanceof AmmunitionWeapon)
			{
				if(image==null)
					image=getHashedMXPImage(H,"WEAPON_"+((AmmunitionWeapon)O).ammunitionType().toUpperCase().replace(' ','_'));
			}
			if(image==null)
				image=getHashedMXPImage(H,"WEAPON_*");
		}
		else
		if(O instanceof Wand)
		{
			image=getHashedMXPImage(H,"WAND_"+O.ID().toUpperCase());
			if(image==null)
			{
				final Ability A=((Wand)O).getSpell();
				if(A!=null)
					image=getHashedMXPImage(H,"WAND_"+A.ID().toUpperCase());
			}
			if(image==null)
				image=getHashedMXPImage(H,"WAND_*");
		}
		else
		if(O instanceof Food)
		{
			image=getHashedMXPImage(H,"FOOD_"+O.ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"FOOD_"+RawMaterial.CODES.NAME(((Food)O).material()));
			if(image==null)
				image=getHashedMXPImage(H,"FOOD_"+RawMaterial.Material.findByMask(((Food)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"FOOD_*");
		}
		else
		if(O instanceof Drink)
		{
			image=getHashedMXPImage(H,"DRINK_"+O.ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"DRINK_"+RawMaterial.CODES.NAME(((Item)O).material()));
			if(image==null)
				image=getHashedMXPImage(H,"DRINK_"+RawMaterial.Material.findByMask(((Item)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"DRINK_*");
		}
		else
		if(O instanceof Light)
		{
			image=getHashedMXPImage(H,"LIGHT_"+O.ID().toUpperCase());
			image=getHashedMXPImage(H,"LIGHT_"+RawMaterial.Material.findByMask(((Light)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"LIGHT_*");
		}
		else
		if(O instanceof Container)
		{
			image=getHashedMXPImage(H,"CONTAINER_"+O.ID().toUpperCase());
			final String lid=((Container)O).hasADoor()?"LID_":"";
			if(image==null)
				image=getHashedMXPImage(H,"CONTAINER_"+lid+RawMaterial.Material.findByMask(((Container)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"CONTAINER_"+lid+"*");
		}
		else
		if(O instanceof Electronics)
			image=getHashedMXPImage(H,"ITEM_ELECTRONICS");
		else
		if(O instanceof MiscMagic)
			image=getHashedMXPImage(H,"ITEM_MISCMAGIC");
		if((image==null)&&(O instanceof Item))
		{
			image=getHashedMXPImage(H,"ITEM_"+O.ID().toUpperCase());
			if(image==null)
				image=getHashedMXPImage(H,"ITEM_"+RawMaterial.CODES.NAME(((Item)O).material()));
			if(image==null)
				image=getHashedMXPImage(H,"ITEM_"+RawMaterial.Material.findByMask(((Item)O).material()&RawMaterial.MATERIAL_MASK).desc());
			if(image==null)
				image=getHashedMXPImage(H,"ITEM_*");
		}
		if(image==null)
			image=getHashedMXPImage(H,"*");
		if(image==null)
			return "";
		return image;
	}

	protected Object msdpStringify(final Object o)
	{
		if(o instanceof StringBuilder)
			return ((StringBuilder)o).toString();
		else
		if(o instanceof Map)
		{
			final Map<String,Object> newO=new HashMap<String,Object>();
			for(final Object key : ((Map<?,?>)o).keySet())
			{
				if(key instanceof StringBuilder)
					newO.put(((StringBuilder)key).toString().toUpperCase(), msdpStringify(((Map<?,?>)o).get(key)));
			}
			return newO;
		}
		else
		if(o instanceof List)
		{
			final List<Object> newO=new LinkedList<Object>();
			for(final Object subO : (List<?>)o)
				newO.add(msdpStringify(subO));
			return newO;
		}
		else
			return o;
	}

	protected Object convertJSONObjectToMsdpMapObject(final Object o)
	{
		if(o instanceof JSONObject)
			return convertJSONObjectToMsdpMap((JSONObject)o);
		if(o instanceof Object[])
		{
			final Object[] objs = (Object[])o;
			final List<Object> lst = new ArrayList<Object>();
			for(final Object o1 : objs)
			{
				final Object o2 = convertJSONObjectToMsdpMapObject(o1);
				if(o2 != null)
					lst.add(o2);
			}
			return lst;
		}
		if(o != null)
			return o.toString();
		return null;
	}

	protected Map<String,Object> convertJSONObjectToMsdpMap(final JSONObject obj)
	{
		final Map<String,Object> map = new HashMap<String,Object>();
		for(final String key : obj.keySet())
		{
			final Object o = obj.get(key);
			final Object oval = convertJSONObjectToMsdpMapObject(o);
			if(oval != null)
				map.put(key, oval);
		}
		return map;
	}

	@SuppressWarnings("unchecked")
	protected Object convertMsdpObjectToJSONObject(final Object o)
	{
		if(o instanceof Map)
		{
			final JSONObject jobj = new JSONObject();
			final Map<String,Object> map = (Map<String,Object>)o;
			for(final String key : map.keySet())
			{
				final Object o1 = map.get(key);
				final Object oval = convertMsdpObjectToJSONObject(o1);
				if(oval != null)
					jobj.put(key, oval);
			}
			return jobj;
		}
		if(o instanceof List)
		{
			final List<Object> lst = (List<Object>)o;
			final List<Object> objs = new ArrayList<Object>(lst.size());
			for(final Object o1 : lst)
			{
				final Object o2 = convertMsdpObjectToJSONObject(o1);
				if(o2 != null)
					objs.add(o2);
			}
			return objs.toArray();
		}
		if(o != null)
		{
			if(o instanceof String)
			{
				final String s = (String)o;
				if(CMath.isLong(s))
					return Long.valueOf(CMath.s_long(s));
				if(CMath.isDouble(s))
					return Double.valueOf(CMath.s_double(s));
				return s;
			}
			else
				return o;
		}
		return null;
	}

	@SuppressWarnings({ "unchecked", "rawtypes" })
	protected Map<String,Object> buildMsdpMap(final byte[] data, final int dataSize)
	{
		final Stack<Object> stack=new Stack<Object>();
		stack.push(new HashMap<StringBuilder,Object>());
		StringBuilder str=null;
		StringBuilder var=null;
		StringBuilder valVar=null;
		int x=-1;
		while(++x<dataSize)
		{
			switch(data[x])
			{
			case Session.MSDP_VAR: // start a string
				str=new StringBuilder("");
				var=str;
				if(stack.peek() instanceof Map)
					((Map)stack.peek()).put(str, "");
				else
				if(stack.peek() instanceof List)
					((List)stack.peek()).add(str);
				break;
			case Session.MSDP_VAL:
			{
				valVar=var;
				var=null;
				str=new StringBuilder("");
				break;
			}
			case Session.MSDP_TABLE_OPEN: // open a table
			{
				final Map<StringBuilder,Object> M=new HashMap<StringBuilder,Object>();
				if((stack.peek() instanceof Map)&&(valVar!=null))
					((Map)stack.peek()).put(valVar, M);
				else
				if(stack.peek() instanceof List)
					((List)stack.peek()).add(M);
				valVar=null;
				stack.push(M);
				break;
			}
			case Session.MSDP_TABLE_CLOSE: // done with table
				if((stack.size()>1)&&(stack.peek() instanceof Map))
					stack.pop();
				break;
			case Session.MSDP_ARRAY_OPEN: // open an array
			{
				final List<Object> M=new LinkedList<Object>();
				if((stack.peek() instanceof Map)&&(valVar!=null))
					((Map)stack.peek()).put(valVar, M);
				else
				if(stack.peek() instanceof List)
					((List)stack.peek()).add(M);
				valVar=null;
				stack.push(M);
				break;
			}
			case Session.MSDP_ARRAY_CLOSE: // close an array
				if((stack.size()>1)&&(stack.peek() instanceof List))
					stack.pop();
				break;
			default:
				if((stack.peek() instanceof Map)&&(valVar!=null))
					((Map)stack.peek()).put(valVar, str);
				else
				if((stack.peek() instanceof List)&&(!((List)stack.peek()).contains(str)))
					((List)stack.peek()).add(str);
				valVar=null;
				if(str!=null)
					str.append(data[x]);
				break;
			}
		}
		return (Map<String,Object>)msdpStringify(stack.firstElement());
	}

	protected enum MSDPListable
	{
		COMMANDS,
		LISTS,
		CONFIGURABLE_VARIABLES,
		REPORTABLE_VARIABLES,
		REPORTED_VARIABLES,
		SENDABLE_VARIABLES
	}

	protected enum MSDPCommand
	{
		LIST,
		SEND,
		REPORT,
		RESET,
		UNREPORT
	}

	protected enum MSDPVariable
	{
		ACCOUNT_NAME,
		CHARACTER_NAME,
		SERVER_ID,
		SERVER_TIME,
		SPECIFICATION,
		AFFECTS,
		ALIGNMENT,
		EXPERIENCE,
		EXPERIENCE_MAX,
		EXPERIENCE_TNL,
		EXPERIENCE_TNL_MAX,
		HEALTH,
		HEALTH_MAX,
		LEVEL,
		MANA,
		MANA_MAX,
		MONEY,
		MOVEMENT,
		MOVEMENT_MAX,
		OPPONENT_LEVEL,
		OPPONENT_HEALTH,
		OPPONENT_HEALTH_MAX,
		OPPONENT_NAME,
		OPPONENT_STRENGTH,
		OPPONENT_RANGE,
		WORLD_TIME,
		ROOM,
		LOCATION,
		ROOM_NAME,
		ROOM_VNUM,
		ROOM_AREA,
		ROOM_TERRAIN,
		ROOM_EXITS,
		ARACHNOS_MUDLIST,
		ARACHNOS_DEVEL,
		ARACHNOS_CHAT
	}

	protected enum MSDPConfigurableVar {

	}

	protected Object getMsdpComparable(final Session session, final MSDPVariable var)
	{
		final MOB M=session.mob();
		switch(var)
		{
		case ACCOUNT_NAME:
			if(M!=null)
				return M;
			break;
		case AFFECTS:
			if(M!=null)
				return Integer.valueOf(M.numAllEffects());
			break;
		case ALIGNMENT:
			if(M!=null)
			{
				final Faction.FRange FR=CMLib.factions().getRange(CMLib.factions().getAlignmentID(),M.fetchFaction(CMLib.factions().getAlignmentID()));
				if(FR!=null)
					return FR.name();
			}
			break;
		case CHARACTER_NAME:
			if(M!=null)
				return M.Name();
			break;
		case EXPERIENCE:
			if(M!=null)
				return Integer.valueOf(M.getExperience());
			break;
		case EXPERIENCE_MAX:
			if(M!=null)
				return Integer.valueOf(M.getExpNextLevel());
			break;
		case EXPERIENCE_TNL:
			if(M!=null)
				return Integer.valueOf(M.getExpNeededLevel());
			break;
		case EXPERIENCE_TNL_MAX:
			if(M!=null)
				return Integer.valueOf(M.getExpNeededLevel());
			break;
		case HEALTH:
			if(M!=null)
				return Integer.valueOf(M.curState().getHitPoints());
			break;
		case HEALTH_MAX:
			if(M!=null)
				return Integer.valueOf(M.maxState().getHitPoints());
			break;
		case LEVEL:
			if(M!=null)
				return Integer.valueOf(M.phyStats().level());
			break;
		case MANA:
			if(M!=null)
				return Integer.valueOf(M.curState().getMana());
			break;
		case MANA_MAX:
			if(M!=null)
				return Integer.valueOf(M.maxState().getMana());
			break;
		case MONEY:
			if(M!=null)
				return Double.valueOf(CMLib.beanCounter().getTotalAbsoluteNativeValue(M));
			break;
		case MOVEMENT:
			if(M!=null)
				return Integer.valueOf(M.curState().getMovement());
			break;
		case MOVEMENT_MAX:
			if(M!=null)
				return Integer.valueOf(M.maxState().getMovement());
			break;
		case OPPONENT_HEALTH:
			if((M!=null)&&(M.getVictim()!=null))
				return Integer.valueOf(M.getVictim().curState().getHitPoints());
			break;
		case OPPONENT_RANGE:
			if((M!=null)&&(M.getVictim()!=null))
				return Integer.valueOf(M.rangeToTarget());
			break;
		case OPPONENT_HEALTH_MAX:
			if((M!=null)&&(M.getVictim()!=null))
				return Integer.valueOf(M.getVictim().maxState().getHitPoints());
			break;
		case OPPONENT_LEVEL:
			if((M!=null)&&(M.getVictim()!=null))
				return Integer.valueOf(M.phyStats().level());
			break;
		case OPPONENT_NAME:
			if((M!=null)&&(M.getVictim()!=null))
				return M.name();
			break;
		case OPPONENT_STRENGTH:
			if(M!=null)
				return (M.getVictim()!=null)?M.getVictim():M;
			break;
		case LOCATION:
		case ROOM:
		case ROOM_NAME:
		case ROOM_VNUM:
		case ROOM_AREA:
		case ROOM_TERRAIN:
		case ROOM_EXITS:
			if((M!=null)&&(M.location()!=null))
				return M.location();
			break;
		case SERVER_ID:
		case SERVER_TIME:
		case SPECIFICATION:
			return this;
		case WORLD_TIME:
			return CMLib.time().globalClock().getShortestTimeDescription();
		default:
			break;
		}
		return "";
	}

	protected byte[] processMsdpSend(final Session session, final String var) throws UnsupportedEncodingException, IOException
	{
		final MSDPVariable type=(MSDPVariable)CMath.s_valueOf(MSDPVariable.class, var.toUpperCase().trim());
		ByteArrayOutputStream buf=new ByteArrayOutputStream();
		if(type == null)
		{
			buf.write(Session.MSDP_VAR);
			buf.write(var.toUpperCase().trim().getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			return buf.toByteArray();
		}
		buf.write(Session.MSDP_VAR);
		buf.write(type.toString().getBytes(Session.MSDP_CHARSET));
		buf.write(Session.MSDP_VAL);
		final MOB M=session.mob();
		switch(type)
		{
		case ACCOUNT_NAME:
			if((M!=null)&&(M.playerStats()!=null))
			{
				if(M.playerStats().getAccount()!=null)
					buf.write(M.playerStats().getAccount().getAccountName().getBytes(Session.MSDP_CHARSET));
				else
					buf.write(M.Name().getBytes(Session.MSDP_CHARSET));
			}
			break;
		case AFFECTS:
			if(M!=null)
			{
				final List<String> affects=new Vector<String>();
				for(int a=0;a<M.numAllEffects();a++)
				{
					final Ability A=M.fetchEffect(a);
					if(A!=null)
						affects.add(A.name());
				}
				buf=new ByteArrayOutputStream();
				buf.write(Session.MSDP_VAR);
				buf.write(type.toString().getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(msdpListToMsdpArray(affects.toArray(new String[0])));
			}
			break;
		case ALIGNMENT:
			if(M!=null)
			{
				final Faction.FRange FR=CMLib.factions().getRange(CMLib.factions().getAlignmentID(),M.fetchFaction(CMLib.factions().getAlignmentID()));
				if(FR!=null)
					buf.write(FR.name().toLowerCase().getBytes(Session.MSDP_CHARSET));
			}
			break;
		case CHARACTER_NAME:
			if(M!=null)
				buf.write(M.name().getBytes(Session.MSDP_CHARSET));
			break;
		case EXPERIENCE:
			if(M!=null)
				buf.write(Integer.toString(M.getExperience()).getBytes(Session.MSDP_CHARSET));
			break;
		case EXPERIENCE_MAX:
			if(M!=null)
				buf.write(Integer.toString(M.getExpNextLevel()).getBytes(Session.MSDP_CHARSET));
			break;
		case EXPERIENCE_TNL:
			if(M!=null)
				buf.write(Integer.toString(M.getExpNeededLevel()).getBytes(Session.MSDP_CHARSET));
			break;
		case EXPERIENCE_TNL_MAX:
			if(M!=null)
				buf.write(Integer.toString(M.getExpNeededLevel()).getBytes(Session.MSDP_CHARSET));
			break;
		case HEALTH:
			if(M!=null)
				buf.write(Integer.toString(M.curState().getHitPoints()).getBytes(Session.MSDP_CHARSET));
			break;
		case HEALTH_MAX:
			if(M!=null)
				buf.write(Integer.toString(M.maxState().getHitPoints()).getBytes(Session.MSDP_CHARSET));
			break;
		case LEVEL:
			if(M!=null)
				buf.write(Integer.toString(M.phyStats().level()).getBytes(Session.MSDP_CHARSET));
			break;
		case MANA:
			if(M!=null)
				buf.write(Integer.toString(M.curState().getMana()).getBytes(Session.MSDP_CHARSET));
			break;
		case MANA_MAX:
			if(M!=null)
				buf.write(Integer.toString(M.maxState().getMana()).getBytes(Session.MSDP_CHARSET));
			break;
		case MONEY:
			if(M!=null)
				buf.write(Double.toString(CMLib.beanCounter().getTotalAbsoluteNativeValue(M)).getBytes(Session.MSDP_CHARSET));
			break;
		case MOVEMENT:
			if(M!=null)
				buf.write(Integer.toString(M.curState().getMovement()).getBytes(Session.MSDP_CHARSET));
			break;
		case MOVEMENT_MAX:
			if(M!=null)
				buf.write(Integer.toString(M.maxState().getMovement()).getBytes(Session.MSDP_CHARSET));
			break;
		case OPPONENT_HEALTH:
			if((M!=null)&&(M.getVictim()!=null))
				buf.write(Integer.toString(M.getVictim().curState().getHitPoints()).getBytes(Session.MSDP_CHARSET));
			break;
		case OPPONENT_RANGE:
			if((M!=null)&&(M.getVictim()!=null))
				buf.write(Integer.toString(M.rangeToTarget()).getBytes(Session.MSDP_CHARSET));
			break;
		case OPPONENT_HEALTH_MAX:
			if((M!=null)&&(M.getVictim()!=null))
				buf.write(Integer.toString(M.getVictim().maxState().getHitPoints()).getBytes(Session.MSDP_CHARSET));
			break;
		case OPPONENT_LEVEL:
			if((M!=null)&&(M.getVictim()!=null))
				buf.write(Integer.toString(M.phyStats().level()).getBytes(Session.MSDP_CHARSET));
			break;
		case OPPONENT_NAME:
			if((M!=null)&&(M.getVictim()!=null))
				buf.write(CMLib.coffeeFilter().colorOnlyFilter(M.getVictim().name(),M.session()).getBytes(Session.MSDP_CHARSET));
			break;
		case OPPONENT_STRENGTH:
			if((M!=null)&&(M.getVictim()!=null))
			{
				Command C=CMClass.getCommand("CONSIDER");
				if(C==null)
					C=CMClass.getCommand("Consider");
				try
				{
					buf.write(C.executeInternal(M, 0, M.getVictim()).toString().getBytes(Session.MSDP_CHARSET));
				}
				catch (final IOException e)
				{
					buf.write(Integer.toString(M.getVictim().phyStats().level()).getBytes(Session.MSDP_CHARSET));
				}
			}
			break;
		case ARACHNOS_MUDLIST:
		{
			buf=new ByteArrayOutputStream();
			buf.write(Session.MSDP_TABLE_OPEN);
			buf.write(Session.MSDP_VAR);
			buf.write("MUD_NAME".getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			buf.write(CMProps.getVar(CMProps.Str.MUD_NAME).getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAR);
			buf.write("MUD_HOST".getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			buf.write(CMProps.getVar(CMProps.Str.MUDDOMAIN).getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAR);
			buf.write("MUD_PORT".getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			buf.write(CMProps.getVar(CMProps.Str.ALLMUDPORTS).getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAR);
			buf.write("MUD_UPTIME".getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			final long uptime = (System.currentTimeMillis() / 1000) - CMLib.host().getUptimeSecs();
			buf.write(Long.toString(uptime).getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAR);
			buf.write("MUD_UPDATE".getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			buf.write(Long.toString(System.currentTimeMillis()).getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAR);
			buf.write("MUD_PLAYERS".getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_VAL);
			buf.write(Long.toString(CMLib.sessions().numSessions()).getBytes(Session.MSDP_CHARSET));
			buf.write(Session.MSDP_TABLE_CLOSE);
			break;
		}
		case LOCATION:
		case ROOM:
			if((M!=null)&&(M.location()!=null))
			{
				final Room R=M.location();
				final String domType;
				if((R.domainType()&Room.INDOORS)==0)
					domType=Room.DOMAIN_OUTDOOR_DESCS[R.domainType()];
				else
					domType=Room.DOMAIN_INDOORS_DESCS[CMath.unsetb(R.domainType(),Room.INDOORS)];
				buf=new ByteArrayOutputStream();
				buf.write(Session.MSDP_VAR);
				buf.write(type.toString().getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(Session.MSDP_TABLE_OPEN);
				buf.write(Session.MSDP_VAR);
				buf.write("VNUM".getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(Integer.toString(Math.abs(CMLib.map().getExtendedRoomID(R).hashCode())).getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAR);
				buf.write("NAME".getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(CMLib.coffeeFilter().colorOnlyFilter(R.displayText(M),M.session()).getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAR);
				buf.write("AREA".getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(R.getArea().Name().getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAR);
				buf.write("TERRAIN".getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(domType.getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAR);
				buf.write("EXITS".getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(Session.MSDP_TABLE_OPEN);
				for(int d=0;d<Directions.NUM_DIRECTIONS();d++)
				{
					final Room R2=R.getRoomInDir(d);
					final Exit E2=R.getExitInDir(d);
					if((R2!=null)
					&&(E2!=null)
					&&(CMLib.flags().canBeSeenBy(E2, M)||M.lastLocation()==R2))
					{
						final String roomID=CMLib.map().getExtendedRoomID(R2);
						if(roomID.length()>0)
						{
							buf.write(Session.MSDP_VAR);
							buf.write(CMLib.directions().getDirectionChar(d).getBytes(Session.MSDP_CHARSET));
							buf.write(Session.MSDP_VAL);
							buf.write(Integer.toString(Math.abs(roomID.hashCode())).getBytes(Session.MSDP_CHARSET));
						}
					}
				}
				buf.write(Session.MSDP_TABLE_CLOSE);
				buf.write(Session.MSDP_TABLE_CLOSE);
			}
			break;
		case ROOM_NAME:
			if((M!=null)&&(M.location()!=null))
				buf.write(CMLib.coffeeFilter().colorOnlyFilter(M.location().displayText(),M.session()).getBytes(Session.MSDP_CHARSET));
			break;
		case ROOM_VNUM:
			if((M!=null)&&(M.location()!=null))
				buf.write(Integer.toString(Math.abs(CMLib.map().getExtendedRoomID(M.location()).hashCode())).getBytes(Session.MSDP_CHARSET));
			break;
		case ROOM_AREA:
			if((M!=null)&&(M.location()!=null))
				buf.write(M.location().getArea().Name().getBytes(Session.MSDP_CHARSET));
			break;
		case ROOM_TERRAIN:
			if((M!=null)&&(M.location()!=null))
			{
				final Room R=M.location();
				final String domType;
				if((R.domainType()&Room.INDOORS)==0)
					domType=Room.DOMAIN_OUTDOOR_DESCS[R.domainType()];
				else
					domType=Room.DOMAIN_INDOORS_DESCS[CMath.unsetb(R.domainType(),Room.INDOORS)];
				buf.write(domType.getBytes(Session.MSDP_CHARSET));
			}
			break;
		case ROOM_EXITS:
			if((M!=null)&&(M.location()!=null))
			{
				final Room R=M.location();
				buf=new ByteArrayOutputStream();
				buf.write(Session.MSDP_VAR);
				buf.write("EXITS".getBytes(Session.MSDP_CHARSET));
				buf.write(Session.MSDP_VAL);
				buf.write(Session.MSDP_TABLE_OPEN);
				for(int d=0;d<Directions.NUM_DIRECTIONS();d++)
				{
					final Room R2=R.getRoomInDir(d);
					final Exit E2=R.getExitInDir(d);
					if((R2!=null)
					&&(E2!=null)
					&&(CMLib.flags().canBeSeenBy(E2, M)||(M.lastLocation()==R2)))
					{
						final String roomID=CMLib.map().getExtendedRoomID(R2);
						if(roomID.length()>0)
						{
							buf.write(Session.MSDP_VAR);
							buf.write(CMLib.directions().getDirectionChar(d).getBytes(Session.MSDP_CHARSET));
							buf.write(Session.MSDP_VAL);
							buf.write(Integer.toString(Math.abs(roomID.hashCode())).getBytes(Session.MSDP_CHARSET));
						}
					}
				}
				buf.write(Session.MSDP_TABLE_CLOSE);
			}
			break;
		case SERVER_ID:
			buf.write(CMProps.getVar(CMProps.Str.MUD_NAME).getBytes(Session.MSDP_CHARSET));
			break;
		case SERVER_TIME:
			buf.write(CMLib.time().date2APTimeString(System.currentTimeMillis()).getBytes(Session.MSDP_CHARSET));
			break;
		case SPECIFICATION:
			buf.write("http://tintin.sourceforge.net/msdp/".getBytes(Session.MSDP_CHARSET));
			break;
		case WORLD_TIME:
			buf.write(CMLib.time().globalClock().getShortestTimeDescription().getBytes(Session.MSDP_CHARSET));
			break;
		default:
			break;
		}
		return buf.toByteArray();
	}

	protected byte[] msdpListToMsdpArray(final Object[] stuff) throws UnsupportedEncodingException, IOException
	{
		final ByteArrayOutputStream buf=new ByteArrayOutputStream();
		buf.write(Session.MSDP_ARRAY_OPEN);
		for(final Object s : stuff)
		{
			buf.write(Session.MSDP_VAL);
			buf.write(s.toString().getBytes(Session.MSDP_CHARSET));
		}
		buf.write(Session.MSDP_ARRAY_CLOSE);
		return buf.toByteArray();
	}

	protected byte[] processMsdpList(final Session session, final String var, final Map<Object,Object> reportables) throws UnsupportedEncodingException, IOException
	{
		final ByteArrayOutputStream buf=new ByteArrayOutputStream();
		final MSDPListable type=(MSDPListable)CMath.s_valueOf(MSDPListable.class, var.toUpperCase().trim());
		if(type == null)
			return buf.toByteArray();
		switch(type)
		{
		case COMMANDS:
			buf.write(msdpListToMsdpArray(MSDPCommand.values()));
			break;
		case LISTS:
			buf.write(msdpListToMsdpArray(MSDPListable.values()));
			break;
		case CONFIGURABLE_VARIABLES:
			buf.write(msdpListToMsdpArray(MSDPConfigurableVar.values()));
			break;
		case REPORTABLE_VARIABLES:
			buf.write(msdpListToMsdpArray(MSDPVariable.values()));
			break;
		case REPORTED_VARIABLES:
		{
			final List<String> set=new Vector<String>(reportables.size());
			for(final Object o : reportables.keySet())
				set.add(o.toString());
			buf.write(msdpListToMsdpArray(set.toArray(new Object[0])));
			break;
		}
		case SENDABLE_VARIABLES:
			buf.write(msdpListToMsdpArray(MSDPVariable.values()));
			break;
		default:
			buf.write((byte) '?');
			break;
		}
		return buf.toByteArray();
	}

	protected String getAbilityGroupName(final int code)
	{
		return (Ability.ACODE.DESCS.get(code&Ability.ALL_ACODES)).toLowerCase()+
				"-"+(Ability.DOMAIN.DESCS.get((code&Ability.ALL_DOMAINS)>>5)).toLowerCase();
	}

	protected void resetMsdpConfigurable(final Session session, final String var, final Map<Object,Object> reportables)
	{
		final MSDPConfigurableVar type=(MSDPConfigurableVar)CMath.s_valueOf(MSDPConfigurableVar.class, var.toUpperCase().trim());
		if(type == null)
			return;
		//TODO: Implement reset command for msdp?
		/*
		The RESET command works like the LIST command, and can be used to reset groups of variables to
		their initial state. Most commonly RESET will be called with REPORTABLE_VARIABLES or
		REPORTED_VARIABLES as the argument, though any LIST option can be used.
		client - IAC SB MSDP MSDP_VAR "RESET" MSDP_VAL "CHESS_MINIGAME" IAC SE	}
		 */
	}

	@Override
	public byte[] pingMsdp(final Session session, final Map<Object,Object> reportables)
	{
		try
		{
			if(reportables.size()==0)
				return null;
			List<Object> broken=null;
			synchronized(reportables)
			{
				Object newValue;
				for(final Entry<Object,Object> e : reportables.entrySet())
				{
					newValue=getMsdpComparable(session, (MSDPVariable)e.getKey());
					if(!e.getValue().equals(newValue))
					{
						reportables.put(e.getKey(),newValue);
						if(broken==null)
							broken=new LinkedList<Object>();
						broken.add(e.getKey());
					}
				}
			}
			if(broken==null)
				return null;
			final ByteArrayOutputStream buf=new ByteArrayOutputStream();
			buf.write(Session.TELNET_IAC);buf.write(Session.TELNET_SB);buf.write(Session.TELNET_MSDP);
			for(final Object var : broken)
				buf.write(processMsdpSend(session,var.toString()));
			buf.write((char)Session.TELNET_IAC);buf.write((char)Session.TELNET_SE);
			return buf.toByteArray();
		}
		catch(final IOException e)
		{
			return null;
		}
	}

	@Override
	public byte[] processMsdp(final Session session, final byte[] data, final int dataSize, final Map<Object,Object> reportables)
	{
		final Map<String,Object> cmds=this.buildMsdpMap(data, dataSize);
		final byte[] result = processMsdpResult(session, cmds, reportables);
		if((result == null)||(result.length==0))
			return null;
		final ByteArrayOutputStream bout = new ByteArrayOutputStream();
		bout.write(Session.TELNET_IAC); bout.write(Session.TELNET_SB); bout.write(Session.TELNET_MSDP);
		try
		{
			bout.write(result); bout.write(Session.TELNET_IAC); bout.write(Session.TELNET_SE);
			return bout.toByteArray();
		}
		catch(final IOException ioe)
		{
			return null;
		}
	}

	protected byte[] processMsdpResult(final Session session, final Map<String,Object> cmds, final Map<Object,Object> reportables)
	{
		try
		{
			final ByteArrayOutputStream buf=new ByteArrayOutputStream();
			if(cmds.containsKey(MSDPCommand.REPORT.toString()))
			{
				synchronized(reportables)
				{
					final Object o=cmds.get(MSDPCommand.REPORT.toString());
					if(o instanceof String)
					{
						final MSDPVariable type=(MSDPVariable)CMath.s_valueOf(MSDPVariable.class, ((String)o).toUpperCase().trim());
						if(type != null)
							reportables.put(type, getMsdpComparable(session, type));
						buf.write(processMsdpSend(session,(String)o));
					}
					else
					if(o instanceof List)
					{
						for(final Object o2 : ((List<?>)o))
						{
							if(o2 instanceof String)
							{
								final MSDPVariable type=(MSDPVariable)CMath.s_valueOf(MSDPVariable.class, ((String)o2).toUpperCase().trim());
								if(type != null)
									reportables.put(type, getMsdpComparable(session, type));
								buf.write(processMsdpSend(session,(String)o2));
							}
						}
					}
				}
			}
			if(cmds.containsKey(MSDPCommand.SEND.toString()))
			{
				final Object o=cmds.get(MSDPCommand.SEND.toString());
				if(o instanceof String)
				{
					buf.write(processMsdpSend(session,(String)o));
				}
				else
				if(o instanceof List)
				{
					for(final Object o2 : ((List<?>)o))
					{
						if(o2 instanceof String)
							buf.write(processMsdpSend(session,(String)o2));
					}
				}
			}
			if(cmds.containsKey(MSDPCommand.LIST.toString()))
			{
				final Object o=cmds.get(MSDPCommand.LIST.toString());
				if(o instanceof String)
				{
					buf.write(Session.MSDP_VAR);
					buf.write(((String)o).getBytes(Session.MSDP_CHARSET));
					buf.write(Session.MSDP_VAL);
					buf.write(processMsdpList(session,(String)o,reportables));
				}
				else
				if(o instanceof List)
				{
					for(final Object o2 : ((List<?>)o))
					{
						if(o2 instanceof String)
						{
							buf.write(Session.MSDP_VAR);
							buf.write(((String)o2).getBytes(Session.MSDP_CHARSET));
							buf.write(Session.MSDP_VAL);
							buf.write(processMsdpList(session,(String)o2,reportables));
						}
					}
				}
			}
			if(cmds.containsKey(MSDPCommand.UNREPORT.toString()))
			{
				final Object o=cmds.get(MSDPCommand.UNREPORT.toString());
				if(o instanceof String)
				{
					final MSDPVariable type=(MSDPVariable)CMath.s_valueOf(MSDPVariable.class, ((String)o).toUpperCase().trim());
					if(type != null)
						reportables.remove(type);
				}
				else
				if(o instanceof List)
				{
					for(final Object o2 : ((List<?>)o))
					{
						if(o2 instanceof String)
						{
							final MSDPVariable type=(MSDPVariable)CMath.s_valueOf(MSDPVariable.class, ((String)o2).toUpperCase().trim());
							if(type != null)
								reportables.remove(type);
						}
					}
				}
			}
			if(cmds.containsKey(MSDPCommand.RESET.toString()))
			{
				final Object o=cmds.get(MSDPCommand.RESET.toString());
				if(o instanceof String)
				{
					resetMsdpConfigurable(session, (String)o, reportables);
				}
				else
				if(o instanceof List)
				{
					for(final Object o2 : ((List<?>)o))
					{
						if(o2 instanceof String)
							resetMsdpConfigurable(session, (String)o2, reportables);
					}
				}
			}
			if(buf.size()==0)
				return null;
			return buf.toByteArray();
		}
		catch(final IOException e)
		{
			return null;
		}
	}

	protected byte[] buildGmcpResponse(final String json)
	{
		final ByteArrayOutputStream bout=new ByteArrayOutputStream();
		try
		{
			final byte[] jsonBytes = json.getBytes(Session.MSDP_CHARSET);
			// fix EOL
			for(int i=0;i<jsonBytes.length-1;i++)
			{
				if(jsonBytes[i]=='\n')
				{
					if(jsonBytes[i+1]=='\r')
					{
						jsonBytes[i]='\r';
						jsonBytes[i+1]='\n';
						i++;
					}
				}
				else
				if(jsonBytes[i]=='\r')
				{
					if(jsonBytes[i+1]=='\n')
					{
						i++;
					}
				}
			}
			bout.write(Session.TELNETBYTES_GMCP_HEAD);
			if(CMSecurity.isDebugging(DbgFlag.GMCP))
				Log.debugOut("GMCP Sent: "+json);
			bout.write(jsonBytes);
			bout.write(Session.TELNETBYTES_END_SB);
		}
		catch (final IOException e)
		{
		}
		return bout.toByteArray();
	}

	protected Map<Integer,List<Ability>> getSkillGroups(final MOB mob)
	{
		final Map<Integer,List<Ability>> allMyGroups=new TreeMap<Integer,List<Ability>>();
		for(int a=0;a<mob.numAllAbilities();a++)
		{
			final Ability A=mob.fetchAbility(a);
			final Integer I=Integer.valueOf(A.classificationCode());
			if(!allMyGroups.containsKey(I))
				allMyGroups.put(I, new LinkedList<Ability>());
			allMyGroups.get(I).add(A);
		}
		return allMyGroups;
	}

	protected Map<Integer,List<Ability>> getEffectGroups(final MOB mob)
	{
		final Map<Integer,List<Ability>> allMyGroups=new TreeMap<Integer,List<Ability>>();
		for(int a=0;a<mob.numAllEffects();a++)
		{
			final Ability A=mob.fetchEffect(a);
			final Integer I=Integer.valueOf(A.classificationCode());
			if(!allMyGroups.containsKey(I))
				allMyGroups.put(I, new LinkedList<Ability>());
			allMyGroups.get(I).add(A);
		}
		return allMyGroups;
	}

	protected String makeGMCPAttribs(final Item I)
	{
		final StringBuffer attribs=new StringBuffer("");
		if(I.amWearingAt(Item.WORN_WIELD))
			attribs.append("l");
		else
		if(!I.amWearingAt(Item.IN_INVENTORY))
			attribs.append("w");
		else
		if((I.rawProperLocationBitmap() != 0)&&(I.rawProperLocationBitmap() != Item.WORN_HELD))
			attribs.append("W");
		if(I instanceof Container)
			attribs.append("c");
		return attribs.toString();
	}

	protected String convertMsdpStreamToJSONString(final byte[] msdpData)
	{
		final Map<String,Object> newMap = buildMsdpMap(msdpData, msdpData.length);
		final Object jsonConversion = convertMsdpObjectToJSONObject(newMap);
		final StringBuilder str = new StringBuilder("");
		new MiniJSON.JSONObject().appendJSONValue(str, jsonConversion);
		return str.toString();
	}

	protected String processGmcpStr(final Session session, final String jsonData,
									final Map<String,Double> supportables,
									final Map<Object,Object> reportables)
	{
		final MiniJSON jsonParser=new MiniJSON();
		try
		{
			final MOB mob=session.mob();
			final String allDoc=jsonData.trim();
			final int pkgSepIndex=allDoc.indexOf(' ');
			String pkg;
			MiniJSON.JSONObject json;
			if(pkgSepIndex>0)
			{
				pkg=allDoc.substring(0,pkgSepIndex);
				final String jsonDoc=allDoc.substring(pkgSepIndex).trim();
				if(jsonDoc.length()==0)
					json=jsonParser.parseObject("{\"root\":{}}");
				else
				if(Character.isLetter(jsonDoc.charAt(0)))
					json=jsonParser.parseObject("{\"root\":\""+jsonDoc+"\"}");
				else
					json=jsonParser.parseObject("{\"root\":"+jsonDoc+"}");
			}
			else
			{
				pkg=allDoc;
				json=null;
			}
			GMCPCommand cmd;
			try
			{
				try
				{
					cmd=GMCPCommand.valueOf(pkg.toLowerCase().replace('.','_'));
				}
				catch(final Exception e)
				{
					if(CMSecurity.isDebugging(DbgFlag.GMCP))
						Log.debugOut("Unknown GMCP Pkg "+pkg.toLowerCase());
					return null;
				}
				switch(cmd)
				{
				case client:
				case client_version:
				case maplevel:
					// what's this do?
					break;
				case msdp:
				{
					if(json != null)
					{
						final Map<String,Object> msdpMap = convertJSONObjectToMsdpMap(json.getCheckedJSONObject("root"));
						final byte[] result = this.processMsdpResult(session, msdpMap, reportables);
						if(result != null)
							return convertMsdpStreamToJSONString(result);
					}
					break;
				}
				case request:
				{
					final StringBuilder str=new StringBuilder(allDoc);
					str.setCharAt(pkgSepIndex, '_');
					return processGmcpStr(session,str.toString(),supportables,reportables);
				}
				case char_login:
				{
					if(mob==null)
					{
						if(json!=null)
							json=json.getCheckedJSONObject("root");
						if(json!=null)
						{
							final String name=json.getCheckedString("name");
							final String pw=json.getCheckedString("password");
							if(session.autoLogin(name, pw))
							{
								return processGmcpStr(session,"char.statusvars",supportables,reportables);
							}
						}
					}
					break;
				}
				case core_hello:
				{
					if(json!=null)
						json=json.getCheckedJSONObject("root");
					if(json != null)
					{
						final String client=json.getCheckedString("client");
						final Object o = json.get("version");
						double ver=0.0;
						if(o!=null)
						{
							final String oStr=o.toString().trim();
							if(CMath.isNumber(oStr))
								ver=CMath.s_double(oStr);
						}
						if(client != null)
							supportables.put(client, Double.valueOf(ver));
					}
					break;
				}
				case char_login_credentials:
				{
					if(json!=null)
						json=json.getCheckedJSONObject("root");
					if((json != null)&&(json.keySet().size()>0))
					{
						final String user;
						if(json.containsKey("account"))
							user=json.getCheckedString("account");
						else
						if(json.containsKey("user"))
							user=json.getCheckedString("user");
						else
						if(json.containsKey("username"))
							user=json.getCheckedString("username");
						else
						if(json.containsKey("name"))
							user=json.getCheckedString("name");
						else
							user=json.getCheckedString("not_account_or_user_or_username_or_name_"+json.toString());
						final String pw=json.getCheckedString("password");
						session.setStat("LOGIN_ACCOUNT", user);
						session.setStat("LOGIN_PASSWORD", pw);
					}
					break;
				}
				case core_supports_set:
					supportables.clear();
					//$FALL-THROUGH$
				case core_supports_add:
				{
					Object[] list = null;
					if(json!=null)
						list=json.getCheckedArray("root");
					final StringBuilder respDoc = new StringBuilder("");
					if(list != null)
					{
						for(final Object o : list)
						{
							String s=o.toString().toLowerCase().trim();
							double ver=1.0;
							final int x=s.indexOf(' ');
							if(x>0)
							{
								if(CMath.isNumber(s.substring(x+1).trim()))
									ver=CMath.s_double(s.substring(x+1).trim());
								s=s.substring(0,x).trim();
							}
							supportables.put(s, Double.valueOf(ver));
							if(s.equalsIgnoreCase("char.login"))
							{
								respDoc.append("Char.Login.Default {");
								respDoc.append("\"type\":[\"password-credentials\"]");
								respDoc.append("}");
							}
						}
					}
					if(respDoc.length()>0)
						return respDoc.toString();
					break;
				}
				case core_supports_remove:
				{
					Object[] list = null;
					if(json!=null)
						list=json.getCheckedArray("root");
					if(list != null)
					{
						for(final Object o : list)
						{
							final String s=o.toString().trim();
							supportables.remove(s.toLowerCase());
						}
					}
					break;
				}
				case core_keepalive:
				{
					session.setIdleTimers();
					break;
				}
				case core_ping:
				{
					return pkg;
				}
				case core_goodbye:
				{
					session.stopSession(true,false,false, false);
					break;
				}
				case ire_composer_setbuffer:
				{
					String buf = null;
					if(json!=null)
						buf=json.getCheckedString("root");
					if(buf != null)
					{
						if(buf.indexOf('\n')>0)
						{
							buf=CMStrings.replaceAll(buf, "\n", "\\n");
							buf=CMStrings.replaceAll(buf, "\r", "");
						}
						else
						if(buf.indexOf('\r')>0)
						{
							buf=CMStrings.replaceAll(buf, "\r", "\\n");
							buf=CMStrings.replaceAll(buf, "\n", "");
						}
						session.setFakeInput(buf);
					}
					break;
				}
				case char_vitals:
				{
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.vitals {");
						doc.append("\"hp\":").append(mob.curState().getHitPoints()).append(",");
						doc.append("\"mana\":").append(mob.curState().getMana()).append(",");
						doc.append("\"moves\":").append(mob.curState().getMovement()).append(",");
						doc.append("\"maxhp\":").append(mob.maxState().getHitPoints()).append(",");
						doc.append("\"maxmana\":").append(mob.maxState().getMana()).append(",");
						doc.append("\"maxmoves\":").append(mob.maxState().getMovement());
						doc.append("}");
						return doc.toString();
					}
					break;
				}
				case room_items_inv:
				{
					if(mob != null)
					{
						final Room R=mob.location();
						if(R!=null)
						{
							final StringBuilder doc=new StringBuilder("room.items.list {");
							doc.append("\"location\":\"room\",");
							doc.append("\"items\":[");
							boolean comma=false;
							for(int i=0;i<R.numItems();i++)
							{
								final Item I=R.getItem(i);
								if((I!=null)&&(I.container()==null))
								{
									if(comma)
										doc.append(",");
									comma=true;
									doc.append("{");
									doc.append("\"id\":").append(Math.abs(I.hashCode())).append(",");
									doc.append("\"name\":\"").append(MiniJSON.toJSONString(I.Name())).append("\"");
									final String attribs = makeGMCPAttribs(I);
									if(attribs.length()>0)
										doc.append(",\"attrib\":\"").append(attribs.toString()).append("\"");
									doc.append("}");
								}
							}
							doc.append("]");
							doc.append("}");
							return doc.toString();
						}
					}
					break;
				}
				case room_items_contents:
				{
					if(mob != null)
					{
						final Room R=mob.location();
						if(json!=null)
							json=json.getCheckedJSONObject("root");
						if((json != null)&&(mob!=null)&&(R!=null))
						{
							final long hashCode = json.getCheckedLong("id").hashCode();
							final StringBuilder doc=new StringBuilder("room.items.list {");
							doc.append("\"location\":\""+hashCode+"\",");
							doc.append("\"items\":[");
							boolean comma=false;
							for(int i=0;i<R.numItems();i++)
							{
								final Item I=R.getItem(i);
								if((I!=null)
								&&(I.container()!=null)
								&&(CMath.abs(I.container().hashCode())==hashCode))
								{
									if(comma)
										doc.append(",");
									comma=true;
									doc.append("{");
									doc.append("\"id\":").append(CMath.abs(I.hashCode())).append(",");
									doc.append("\"name\":\"").append(MiniJSON.toJSONString(I.Name())).append("\"");
									final String attribs = makeGMCPAttribs(I);
									if(attribs.length()>0)
										doc.append(",\"attrib\":\"").append(attribs.toString()).append("\"");
									doc.append("}");
								}
							}
							doc.append("]");
							doc.append("}");
							return doc.toString();
						}
					}
					break;
				}
				case room_mobiles:
				{
					if(mob != null)
					{
						final Room R=mob.location();
						if(R!=null)
						{
							final StringBuilder doc=new StringBuilder("room.mobiles {");
							doc.append("\"npcs\":[");
							boolean comma=false;
							for(int r=0;r<R.numInhabitants();r++)
							{
								final MOB M=R.fetchInhabitant(r);
								if((M!=null)&&(!M.isPlayer()))
								{
									if(comma)
										doc.append(",");
									comma=true;
									final String rname = R.getContextName(M);
									doc.append("{\""+MiniJSON.toJSONString(M.Name())+"\":\"").append(MiniJSON.toJSONString(rname)).append("\"}");
								}
							}
							doc.append("]}");
							return doc.toString();
						}
					}
					break;
				}
				case room_players:
				{
					if(mob != null)
					{
						final Room R=mob.location();
						if(R!=null)
						{
							final StringBuilder doc=new StringBuilder("room.players {");
							doc.append("\"pcs\":[");
							boolean comma=false;
							for(int r=0;r<R.numInhabitants();r++)
							{
								final MOB M=R.fetchInhabitant(r);
								if((M!=null)&&(M.isPlayer()))
								{
									if(comma)
										doc.append(",");
									comma=true;
									final String lname=(M.Name().equals(M.name())?M.titledName(mob):M.name(mob));
									doc.append("{\""+M.Name()+"\":\"").append(MiniJSON.toJSONString(lname)).append("\"}");
								}
							}
							doc.append("]}");
							return doc.toString();
						}
					}
					break;
				}
				case char_items_inv:
				{
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.items.list {");
						doc.append("\"location\":\"inv\",");
						doc.append("\"items\":[");
						boolean comma=false;
						for(int i=0;i<mob.numItems();i++)
						{
							final Item I=mob.getItem(i);
							if((I!=null)&&(I.container()==null))
							{
								if(comma)
									doc.append(",");
								comma=true;
								doc.append("{");
								doc.append("\"id\":").append(CMath.abs(I.hashCode())).append(",");
								doc.append("\"name\":\"").append(MiniJSON.toJSONString(I.Name())).append("\"");
								final String attribs = makeGMCPAttribs(I);
								if(attribs.length()>0)
									doc.append(",\"attrib\":\"").append(attribs.toString()).append("\"");
								doc.append("}");
							}
						}
						doc.append("]");
						doc.append("}");
						return doc.toString();
					}
					break;
				}
				case char_items_contents:
				{
					if(json!=null)
						json=json.getCheckedJSONObject("root");
					if((json != null)&&(mob!=null))
					{
						final long hashCode = json.getCheckedLong("id").hashCode();
						final StringBuilder doc=new StringBuilder("char.items.list {");
						doc.append("\"location\":\""+hashCode+"\",");
						doc.append("\"items\":[");
						boolean comma=false;
						for(int i=0;i<mob.numItems();i++)
						{
							final Item I=mob.getItem(i);
							if((I!=null)
							&&(I.container()!=null)
							&&(CMath.abs(I.container().hashCode())==hashCode))
							{
								if(comma)
									doc.append(",");
								comma=true;
								doc.append("{");
								doc.append("\"id\":").append(CMath.abs(I.hashCode())).append(",");
								doc.append("\"name\":\"").append(MiniJSON.toJSONString(I.Name())).append("\"");
								final String attribs = makeGMCPAttribs(I);
								if(attribs.length()>0)
									doc.append(",\"attrib\":\"").append(attribs.toString()).append("\"");
								doc.append("}");
							}
						}
						doc.append("]");
						doc.append("}");
						return doc.toString();
					}
					break;
				}
				case char_statusvars:
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.statusvars {");
						doc.append("\"level\":").append(mob.phyStats().level()).append(",");
						doc.append("\"race\":\"").append(MiniJSON.toJSONString(mob.charStats().raceName())).append("\"");
						final List<String> clans=new LinkedList<String>();
						for(final Pair<Clan,Integer> p : mob.clans())
							clans.add(MiniJSON.toJSONString(p.first.name()));
						if(clans.size()==1)
							doc.append(",\"guild\":\"").append(clans.get(0)).append("\"");
						else
						if(clans.size()>1)
						{
							doc.append(",\"guild\":[");
							for(int i=0;i<clans.size();i++)
							{
								if(i>0)
									doc.append(",");
								doc.append("\"").append(clans.get(i)).append("\"");
							}
							doc.append("]");
						}
						doc.append("}");
						return doc.toString();
					}
					break;
				case request_char:
				case char_base:
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.base {");
						doc.append("\"name\":\"").append(mob.name()).append("\"").append(",");
						doc.append("\"class\":\"").append(mob.charStats().getCurrentClass().baseClass()).append("\"").append(",");
						doc.append("\"subclass\":\"").append(MiniJSON.toJSONString(mob.charStats().displayClassName())).append("\"").append(",");
						doc.append("\"race\":\"").append(MiniJSON.toJSONString(mob.charStats().raceName())).append("\"").append(",");
						doc.append("\"perlevel\":").append(mob.getExpNextLevel()).append(",");
						doc.append("\"prevlevel\":").append(mob.getExpPrevLevel());
						final Ability A = mob.fetchEffect("ExtraData");
						if(A!=null)
						{
							final MiniJSON.JSONObject obj = new MiniJSON.JSONObject();
							for(final String key : A.getStatCodes())
							{
								if(key.toLowerCase().startsWith("gmcp_"))
									obj.put(key.toLowerCase().substring(5), A.getStat(key));
							}
							doc.append(",\"extradata\":").append(obj.toString());
						}
						else
							doc.append(",\"extradata\":{}");
						final String title = (mob.playerStats()!=null)?mob.playerStats().getActiveTitle():null;
						if(title!=null)
							doc.append(",\"pretitle\":\"").append(MiniJSON.toJSONString(title)).append("\"");
						final List<String> clans=new LinkedList<String>();
						for(final Pair<Clan,Integer> p : mob.clans())
							clans.add(MiniJSON.toJSONString(p.first.name()));
						if(clans.size()==1)
							doc.append(",\"clan\":\"").append(clans.get(0)).append("\"");
						else
						if(clans.size()>1)
						{
							doc.append(",\"clan\":[");
							for(int i=0;i<clans.size();i++)
							{
								if(i>0)
									doc.append(",");
								doc.append("\"").append(clans.get(i)).append("\"");
							}
							doc.append("]");
						}
						doc.append("}");
						return doc.toString();
					}
					break;
				case char_maxstats:
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.maxstats {");
						doc.append("\"maxhp\":").append(mob.maxState().getHitPoints()).append(",");
						doc.append("\"maxmana\":").append(mob.maxState().getMana()).append(",");
						doc.append("\"maxmoves\":").append(mob.maxState().getMovement());
						doc.append("}");
						return doc.toString();
					}
					break;
				case char_status:
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.status {");
						doc.append("\"level\":").append(mob.phyStats().level()).append(",");
						doc.append("\"tnl\":").append(mob.getExpNeededLevel()).append(",");
						doc.append("\"xpnl\":").append(mob.getExpNextLevel()).append(",");
						doc.append("\"xppl\":").append(mob.getExpPrevLevel()).append(",");
						doc.append("\"hunger\":").append(mob.curState().getHunger()).append(",");
						doc.append("\"thirst\":").append(mob.curState().getThirst()).append(",");
						doc.append("\"fatigue\":").append(mob.curState().getFatigue()).append(",");
						if(mob.playerStats()!=null)
							doc.append("\"stink_pct\":").append(CMath.round(100.0 * mob.playerStats().getHygiene()/PlayerStats.HYGIENE_DELIMIT)).append(",");
						final int align=mob.fetchFaction(CMLib.factions().getAlignmentID());
						if(align!=Integer.MAX_VALUE)
							doc.append("\"align\":").append(align).append(",");
						final String autoReactionTypeStr=CMProps.getVar(CMProps.Str.AUTOREACTION).trim();
						if(autoReactionTypeStr.length()>0)
						{
							final Area A = CMLib.map().areaLocation(mob);
							if(A!=null)
							{
								final Faction F = CMLib.factions().getSpecialAreaFaction(A);
								if(F != null)
								{
									final int f = mob.fetchFaction(F.factionID());
									if(f < Integer.MAX_VALUE)
										doc.append("\"faction\":").append(f).append(",");
								}
							}
						}
						int state=3;
						if(session.isAfk())
							state=4;
						else
						if(CMLib.flags().isSleeping(mob))
							state=9;
						else
						if(CMLib.flags().isSitting(mob))
							state=11;
						else
						if(mob.getVictim()!=null)
							state=8;
						else
						if(mob.isAttributeSet(MOB.Attrib.SYSOPMSGS))
							state=6;
						else
						if(mob.isAttributeSet(MOB.Attrib.AUTORUN))
							state=12;
						doc.append("\"state\":").append(state).append(",");
						final Rideable rd = mob.riding();
						if(rd != null)
						{
							doc.append("\"pos\":\"")
								.append(CMStrings.capitalizeAndLower(rd.stateString(mob)))
								.append(" ").append(rd.name(mob)).append("\"");
						}
						else
						{
							doc.append("\"pos\":\"").append(
										CMLib.flags().isSleeping(mob)?"Sleeping":
										CMLib.flags().isSitting(mob)?"Sitting":
										"Standing"
										).append("\"");
						}
						final MOB vicM=mob.getVictim();
						if(vicM!=null)
						{
							doc.append(",");
							doc.append("\"enemy\":\"").append(vicM.name()).append("\",");
							doc.append("\"enemyrange\":").append(mob.rangeToTarget()).append(",");
							doc.append("\"enemypct\":").append(Math.round((double)vicM.curState().getHitPoints()/(double)vicM.maxState().getHitPoints()*100.0));
						}
						doc.append("}");
						return doc.toString();
					}
					else
					{
						final StringBuilder doc=new StringBuilder("char.status {");
						doc.append("\"state\":").append(1);
						doc.append("}");
						return doc.toString();
					}
				case char_worth:
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("char.worth {");
						doc.append("\"gold\":").append(CMLib.beanCounter().getTotalAbsoluteNativeValue(mob)).append(",");
						doc.append("\"qp\":").append(mob.getQuestPoint()).append(",");
						//doc.append("\"tp\":").append(mob.getTrains()).append(",");
						doc.append("\"trains\":").append(mob.getTrains()).append(",");
						doc.append("\"pracs\":").append(mob.getPractices());
						doc.append("}");
						return doc.toString();
					}
					break;
				case request_area:
				case request_sectors:
				case request_room:
				case room_info:
					if(mob!=null)
					{
						final Room room=mob.location();
						if(room != null)
						{
							final StringBuilder doc=new StringBuilder("room.info {");
							final String roomID=CMLib.map().getExtendedRoomID(room);
							final String domType;
							if((room.domainType()&Room.INDOORS)==0)
								domType=Room.DOMAIN_OUTDOOR_DESCS[room.domainType()];
							else
								domType=Room.DOMAIN_INDOORS_DESCS[CMath.unsetb(room.domainType(),Room.INDOORS)];
							String move="normal";
							if(CMLib.flags().isCrawlable(room))
								move="crawl";
							else
							if(CMLib.flags().isWateryRoom(room))
								move="swim";
							else
							if(CMLib.flags().isAiryRoom(room))
								move="fly";
							doc.append("\"num\":").append(CMath.abs(roomID.hashCode())).append(",")
								.append("\"id\":\"").append(roomID).append("\",")
								.append("\"name\":\"").append(MiniJSON.toJSONString(room.displayText(mob))).append("\",")
								.append("\"zone\":\"").append(MiniJSON.toJSONString(room.getArea().name())).append("\",")
								.append("\"desc\":\"").append(MiniJSON.toJSONString(room.description(mob))).append("\",")
								.append("\"terrain\":\"").append(domType.toLowerCase()).append("\",")
								.append("\"move\":\"").append(move).append("\",")
								.append("\"details\":\"").append("\",");
							final Ability A = room.fetchEffect("ExtraData");
							if(A!=null)
							{
								final MiniJSON.JSONObject obj = new MiniJSON.JSONObject();
								for(final String key : A.getStatCodes())
								{
									if(key.toLowerCase().startsWith("gmcp_"))
										obj.put(key.toLowerCase().substring(5), A.getStat(key));
								}
								doc.append("\"extradata\":").append(obj.toString()).append(",");
							}
							else
								doc.append("\"extradata\":{},");
							doc.append("\"exits\":{");
							boolean comma=false;
							for(int d=0;d<Directions.NUM_DIRECTIONS();d++)
							{
								final Room R2=room.getRoomInDir(d);
								final Exit E2=room.getExitInDir(d);
								if((R2!=null)
								&&(E2!=null)
								&&(CMLib.flags().canBeSeenBy(E2, mob)||(mob.lastLocation()==R2)))
								{
									final String room2ID=CMLib.map().getExtendedRoomID(R2);
									if(room2ID.length()>0)
									{
										if(comma)
											doc.append(",");
										comma=true;
										doc.append("\""+CMLib.directions().getDirectionChar(d)+"\":")
											.append(CMath.abs(room2ID.hashCode()));
									}
								}
							}
							doc.append("},");
							doc.append("\"idexits\":{");
							comma=false;
							for(int d=0;d<Directions.NUM_DIRECTIONS();d++)
							{
								final Room R2=room.getRoomInDir(d);
								final Exit E2=room.getExitInDir(d);
								if((R2!=null)
								&&(E2!=null)
								&&(CMLib.flags().canBeSeenBy(E2, mob)||(mob.lastLocation()==R2)))
								{
									final String room2ID=CMLib.map().getExtendedRoomID(R2);
									if(room2ID.length()>0)
									{
										if(comma)
											doc.append(",");
										comma=true;
										doc.append("\""+CMLib.directions().getDirectionChar(d)+"\":\"")
											.append(room2ID).append("\"");
									}
								}
							}
							doc.append("},");
							if(room.getGridParent() != null)
							{
								final String parentID=room.getGridParent().roomID();
								final XYVector vec = room.getGridParent().getRoomXY(room);
								doc.append("\"coord\":{");
								doc.append("\"id\":"+Math.abs(parentID.hashCode())+",");
								doc.append("\"x\":"+((vec==null)?-1:vec.x)+",");
								doc.append("\"y\":"+((vec==null)?-1:vec.y)+",");
								doc.append("\"cont\":0"); // what is this? continent?
								doc.append("}");
							}
							else
							if(room.getArea() instanceof GridZones)
							{
								final XYVector vec = ((GridZones)room.getArea()).getRoomXY(room);
								doc.append("\"coord\":{");
								doc.append("\"id\":0,");
								doc.append("\"x\":"+((vec==null)?-1:vec.x)+",");
								doc.append("\"y\":"+((vec==null)?-1:vec.y)+",");
								doc.append("\"cont\":0"); // what is this? continent?
								doc.append("}");
							}
							else
								doc.append("\"coord\":{\"id\":0,\"x\":-1,\"y\":-1,\"cont\":0}");
							doc.append("}");
							return doc.toString();
						}
					}
					break;
				case request_exits:
				case room_exits:
					if(mob!=null)
					{
						final Room room=mob.location();
						if(room != null)
						{
							final StringBuilder doc=new StringBuilder("room.exits {");
							doc.append("\"exits\":{");
							boolean comma=false;
							for(int d=0;d<Directions.NUM_DIRECTIONS();d++)
							{
								final Room R2=room.getRoomInDir(d);
								final Exit E2=room.getExitInDir(d);
								if((R2!=null)
								&&(E2!=null)
								&&(CMLib.flags().canBeSeenBy(E2, mob)||(mob.lastLocation()==R2)))
								{
									final String room2ID=CMLib.map().getExtendedRoomID(R2);
									if(room2ID.length()>0)
									{
										String move="normal";
										if(CMLib.flags().isCrawlable(R2)||CMLib.flags().isCrawlable(E2))
											move="crawl";
										else
										if(CMLib.flags().isWateryRoom(R2)||CMLib.flags().isSwimming(E2))
											move="swim";
										else
										if(CMLib.flags().isAiryRoom(R2)||CMLib.flags().isFlying(E2))
											move="fly";
										if(comma)
											doc.append(",");
										comma=true;
										doc.append("\""+CMLib.directions().getDirectionChar(d)+"\": {")
											.append("\"id\":").append(CMath.abs(room2ID.hashCode())).append(",")
											.append("\"door\":\"").append(E2.hasADoor()?"door":"").append("\",")
											.append("\"open\":").append(""+E2.isOpen()).append(",")
											.append("\"locked\":").append(""+E2.isLocked()).append(",")
											.append("\"move\":\"").append(move).append("\"")
											.append("}");
									}
								}
							}
							doc.append("},\"idexits\":{");
							comma=false;
							for(int d=0;d<Directions.NUM_DIRECTIONS();d++)
							{
								final Room R2=room.getRoomInDir(d);
								final Exit E2=room.getExitInDir(d);
								if((R2!=null)
								&&(E2!=null)
								&&(CMLib.flags().canBeSeenBy(E2, mob)||(mob.lastLocation()==R2)))
								{
									final String room2ID=CMLib.map().getExtendedRoomID(R2);
									if(room2ID.length()>0)
									{
										String move="normal";
										if(CMLib.flags().isCrawlable(R2)||CMLib.flags().isCrawlable(E2))
											move="crawl";
										else
										if(CMLib.flags().isWateryRoom(R2)||CMLib.flags().isSwimming(E2))
											move="swim";
										else
										if(CMLib.flags().isAiryRoom(R2)||CMLib.flags().isFlying(E2))
											move="fly";
										if(comma)
											doc.append(",");
										comma=true;
										doc.append("\""+CMLib.directions().getDirectionChar(d)+"\": {")
											.append("\"id\":\"").append(room2ID).append("\",")
											.append("\"door\":\"").append(E2.hasADoor()?"door":"").append("\",")
											.append("\"move\":\"").append(move).append("\"")
											.append("}");
									}
								}
							}
							doc.append("}");
							doc.append("}");
							return doc.toString();
						}
					}
					break;
				case request_quest:
					// comm.quest responds whenever quest stuff happens..
					// comm.quest {"action": "start", "targ": "a swamp ape", "room": "Swamp Ape Enclosure", "area": "Aardwolf Zoological Park", "timer": 52 }
					// for request quest, a simple response:
					// comm.quest {"action": "status", "targ": "A spirit of strong essence", "room": "The Path of the Dead", "area": "The Deadlights", "timer": 60 }
					return "comm.quest {\"action\": \"status\", \"status\": \"ready\" }";
				case rawcolor:
					// ardwolf stuff -- no idea
					break;
				case request_group:
				case group:
					if(mob!=null)
					{
						final StringBuilder doc=new StringBuilder("group {");
						final Set<MOB> group=mob.getGroupMembers(new HashSet<MOB>());
						final MOB leaderM=mob.getGroupLeader();
						doc.append("\"groupname\":\"").append(leaderM.name(mob)).append("s group").append("\",")
							.append("\"leader\":\"").append(leaderM.name(mob)).append("\",")
							.append("\"status\":\"").append("Private").append("\",")
							.append("\"count\":").append(group.size()).append(",");
						if(leaderM.isInCombat()||mob.isInCombat())
						{
							final MOB victim = mob.isInCombat()?mob.getVictim():leaderM.getVictim();
							final MOB vicvic = (victim != null)?victim.getVictim():null;
							if(vicvic != null)
								doc.append("\"tank\":\"").append(vicvic.name(mob)).append("\",");
						}
						doc.append("\"members\":[");
						boolean comma=false;
						for(final MOB M : group)
						{
							if(comma)
								doc.append(",");
							comma=true;
							doc.append("{\"name\":\"").append(M.name(mob)).append("\",")
								.append("\"info\":{")
								.append("\"hp\":").append(M.curState().getHitPoints()).append(",")
								.append("\"mhp\":").append(M.maxState().getHitPoints()).append(",")
								.append("\"mn\":").append(M.curState().getMana()).append(",")
								.append("\"mmn\":").append(M.maxState().getMana()).append(",")
								.append("\"mv\":").append(M.curState().getMovement()).append(",")
								.append("\"mmv\":").append(M.maxState().getMovement()).append(",")
								.append("\"lvl\":").append(M.phyStats().level()).append(",");
							final int align=M.fetchFaction(CMLib.factions().getAlignmentID());
							if(align!=Integer.MAX_VALUE)
								doc.append("\"align\":").append(align).append(",");
							doc.append("\"tnl\":").append(M.getExpNeededLevel());
							doc.append("}");
							doc.append("}");
						}
						doc.append("]");
						doc.append("}");
						return doc.toString();
					}
					break;
				case comm_channel:
					break;
				case comm_channel_players:
					if(mob != null)
					{
						final StringBuilder doc=new StringBuilder("comm.channel.players [");
						for(final Session sess : CMLib.sessions().allIterable())
						{
							if(sess != null)
							{
								MOB M=sess.mob();
								if((M!=null)&&(M.soulMate()!=null))
									M=M.soulMate();
								if((M != null)
								&&(M!=mob)
								&&(((!CMLib.flags().isCloaked(M))
									||((CMSecurity.isAllowedAnywhere(mob,CMSecurity.SecFlag.CLOAK)||CMSecurity.isAllowedAnywhere(mob,CMSecurity.SecFlag.WIZINV))&&(mob.phyStats().level()>=M.phyStats().level()))))
								&&(M.phyStats().level()>0))
								{
									doc.append("{");
									doc.append("\"name\":\""+MiniJSON.toJSONString(M.name(mob))).append(",");
									doc.append("\"channels\":[");
									for(int i=0;i<CMLib.channels().getNumChannels();i++)
									{
										final ChannelsLibrary.CMChannel channel=CMLib.channels().getChannel(i);
										if(CMLib.channels().mayReadThisChannel(mob, true, M, i, false))
											doc.append("\"").append(MiniJSON.toJSONString(channel.name().toLowerCase())).append("\",");
									}
									if(doc.charAt(doc.length()-1)==',')
										doc.deleteCharAt(doc.length()-1);
									doc.append("]}");
								}
							}
						}
						doc.append("]");
					}
					break;
				case char_skills_get:
				case char_effects_get:
					if(json!=null)
						json=json.getCheckedJSONObject("root");
					if(mob!=null)
					{
						String group=null;
						String name=null;
						if(json != null)
						{
							if(json.containsKey("group"))
								group=json.getCheckedString("group").toLowerCase().trim();
							if(json.containsKey("name"))
								name=json.getCheckedString("name").toLowerCase().trim();
						}
						if((group != null)&&(group.length()>0)
						&&((name==null)||(name.length()==0)))
						{
							final boolean all = group.equalsIgnoreCase("all");
							final Map<Integer,List<Ability>> allMyGroups;
							final StringBuilder doc;
							if(cmd == GMCPCommand.char_effects_get)
							{
								allMyGroups=getEffectGroups(mob);
								doc = new StringBuilder("char.effects.list {");
							}
							else
							{
								allMyGroups=getSkillGroups(mob);
								doc = new StringBuilder("char.skills.list {");
							}
							for(final Integer grp : allMyGroups.keySet())
							{
								final String groupName=this.getAbilityGroupName(grp.intValue());
								if(all||groupName.equals(group))
								{
									doc.append("\""+MiniJSON.toJSONString(groupName)+"\":");
									doc.append("[");
									for(final Ability A : allMyGroups.get(grp))
										doc.append("\"").append(MiniJSON.toJSONString(A.name())).append("\",");
									doc.setCharAt(doc.length()-1,']');
									if(!all)
										break;
									doc.append(",");
								}
							}
							if(doc.charAt(doc.length()-1)==',')
								doc.setCharAt(doc.length()-1,'}');
							else
								doc.append("}");
							return doc.toString();
						}
						if((group != null)&&(group.length()>0)
						&&(name!=null)&&(name.length()!=0))
						{
							final StringBuilder doc;
							final Enumeration<Ability> enuA;
							if(cmd == GMCPCommand.char_effects_get)
							{
								doc=new StringBuilder("char.effects.info {");
								enuA = mob.effects();
							}
							else
							{
								doc=new StringBuilder("char.skills.info {");
								enuA = mob.allAbilities();
							}
							for(;enuA.hasMoreElements();)
							{
								final Ability A=enuA.nextElement();
								if((A!=null)&&(A.name().toLowerCase().equals(name)))
								{
									doc.append("\"group\":\""+MiniJSON.toJSONString(getAbilityGroupName(A.abilityCode()))+"\",");
									doc.append("\"skill\":\""+MiniJSON.toJSONString(A.name())+"\",");
									doc.append("\"info\":\""+MiniJSON.toJSONString(CMLib.help().getHelpText(A.Name().toUpperCase(), mob, false).toString())+"\"");
									break;
								}
							}
							doc.append("}");
							return doc.toString();
						}
						else
						{
							final StringBuilder doc;
							final Map<Integer,List<Ability>> allMyGroups;
							if(cmd == GMCPCommand.char_effects_get)
							{
								doc=new StringBuilder("char.effects.groups [");
								allMyGroups=getEffectGroups(mob);
							}
							else
							{
								doc=new StringBuilder("char.skills.groups [");
								allMyGroups=getSkillGroups(mob);
							}
							if(allMyGroups.size()>0)
							{
								for(final Integer grp : allMyGroups.keySet())
								{
									final String groupName=this.getAbilityGroupName(grp.intValue());
									doc.append("\"").append(MiniJSON.toJSONString(groupName)).append("\",");
								}
								doc.setCharAt(doc.length()-1,']');
							}
							else
								doc.append("]");
							return doc.toString();
						}
					}
					break;
				default:
					break;
				}
				return null;
			}
			catch(final Exception e)
			{
				Log.errOut("Error parsing GMCP Package: "+pkg+": "+e.getMessage());
				if(CMSecurity.isDebugging(DbgFlag.GMCP))
					Log.errOut(e);
				return null;
			}
		}
		catch (final MJSONException e)
		{
			Log.errOut("Error parsing GMCP JSON: "+e.getMessage());
			if(CMSecurity.isDebugging(DbgFlag.GMCP))
				Log.errOut("JSON: "+jsonData);
			return null;
		}
	}

	@Override
	public byte[] processGmcp(final Session session, final String data, final Map<String,Double> supportables, final Map<Object,Object> reportables)
	{
		if(CMSecurity.isDebugging(DbgFlag.GMCP))
			Log.debugOut("GMCP Recv: "+data);
		final String doc=processGmcpStr(session, data, supportables, reportables);
		if(doc != null)
		{
			if(CMSecurity.isDebugging(DbgFlag.GMCP))
				Log.debugOut("GMCP Sent: "+doc);
			return buildGmcpResponse(doc);
		}
		return null;
	}

	protected byte[] possiblePingGmcp(final Session session, final Map<String,Long> reporteds, final Map<String,Double> supportables, final String command, final Map<Object,Object> reportables)
	{
		if(CMSecurity.isDebugging(DbgFlag.GMCP))
			Log.debugOut("GMCP Ping: "+command);
		final String chunkStr=processGmcpStr(session, command, supportables, reportables);
		if(chunkStr!=null)
		{
			final Long oldHash=reporteds.get(command);
			final long newHash=chunkStr.hashCode();
			if((oldHash==null)||(oldHash.longValue()!=newHash))
			{
				reporteds.put(command, Long.valueOf(newHash));
				if(CMSecurity.isDebugging(DbgFlag.GMCP))
					Log.debugOut("GMCP Sent: "+chunkStr);
				return buildGmcpResponse(chunkStr);
			}
		}
		return null;
	}

	@Override
	public byte[] invokeRoomChangeGmcp(final Session session, final Map<String,Long> reporteds, final Map<String,Double> supportables, final Map<Object,Object> reportables)
	{
		if(supportables.size()==0)
			return null;
		final MOB mob=session.mob();
		if(mob==null)
			return null;
		final Room room;
		synchronized(mob)
		{
			room = mob.location();
		}
		if(room == null)
			return null;
		try
		{
			boolean updateRoomHash = false;
			final ByteArrayOutputStream bout=new ByteArrayOutputStream();
			byte[] buf;
			if(supportables.containsKey("room.info")
			||supportables.containsKey("room"))
			{
				final Long oldRoomHash=reporteds.get("system.currentRoom");
				if((oldRoomHash==null)
				||(room.hashCode() != oldRoomHash.intValue()))
				{
					updateRoomHash = true;
					final String command="room.info";
					final char[] cmd=command.toCharArray();
					buf=processGmcp(session, new String(cmd), supportables, reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			if(supportables.containsKey("room.exits")
			||supportables.containsKey("room"))
			{
				final Long oldRoomHash=reporteds.get("system.currentRoom");
				if((oldRoomHash==null)
				||(room.hashCode() != oldRoomHash.intValue()))
				{
					updateRoomHash = true;
					final String command="room.exits";
					final char[] cmd=command.toCharArray();
					buf=processGmcp(session, new String(cmd), supportables, reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			if(updateRoomHash)
				reporteds.put("system.currentRoom", Long.valueOf(room.hashCode()));
			if(supportables.containsKey("room.mobiles")
				||supportables.containsKey("room"))
			{
				final Long oldRoomHash=reporteds.get("system.currentRoomMobiles");
				int mobileHash = 0;
				for(int i=0;i<room.numInhabitants();i++)
				{
					final MOB M = room.fetchInhabitant(i);
					if((M != null)&&(!M.isPlayer()))
						mobileHash += M.hashCode();
				}
				if((oldRoomHash==null)
				||(mobileHash != oldRoomHash.intValue()))
				{
					reporteds.put("system.currentRoomMobiles", Long.valueOf(mobileHash));
					final String command="room.mobiles";
					final char[] cmd=command.toCharArray();
					buf=processGmcp(session, new String(cmd), supportables, reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			if(supportables.containsKey("room.players")
				||supportables.containsKey("room"))
			{
				final Long oldRoomHash=reporteds.get("system.currentRoomPlayers");
				int playerHash = 0;
				for(int i=0;i<room.numInhabitants();i++)
				{
					final MOB M = room.fetchInhabitant(i);
					if((M != null)&&(M.isPlayer()))
						playerHash += M.hashCode();
				}
				if((oldRoomHash==null)
				||(playerHash != oldRoomHash.intValue()))
				{
					reporteds.put("system.currentRoomPlayers", Long.valueOf(playerHash));
					final String command="room.players";
					final char[] cmd=command.toCharArray();
					buf=processGmcp(session, new String(cmd), supportables, reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			if(supportables.containsKey("room.items.inv")
				||supportables.containsKey("room.items")
				||supportables.containsKey("room"))
			{
				final Long oldRoomHash=reporteds.get("system.currentRoomItems");
				int itemHash = 0;
				for(int i=0;i<room.numItems();i++)
				{
					final Item I = room.getItem(i);
					if((I != null) && (I.container()==null))
						itemHash += I.hashCode();
				}
				if((oldRoomHash==null)
				||(itemHash != oldRoomHash.intValue()))
				{
					reporteds.put("system.currentRoomItems", Long.valueOf(itemHash));
					final String command="room.items.inv";
					final char[] cmd=command.toCharArray();
					buf=processGmcp(session, new String(cmd), supportables, reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			if(bout.size()==0)
				return null;
			return bout.toByteArray();
		}
		catch(final java.io.IOException ioe)
		{
			if(CMSecurity.isDebugging(DbgFlag.TELNET))
				Log.errOut(ioe);
		}
		catch(final Throwable t)
		{
			Log.errOut(t);
		}
		return null;
	}

	@Override
	public byte[] pingGmcp(final Session session, final Map<String,Long> reporteds, final Map<String,Double> supportables, final Map<Object,Object> reportables)
	{
		try
		{
			final Long nextTruePingReport=reporteds.get("system.nextTruePing");
			final long now=System.currentTimeMillis();
			final boolean charSupported=supportables.containsKey("char");
			final ByteArrayOutputStream bout=new ByteArrayOutputStream();
			final MOB mob=session.mob();
			byte[] buf;
			if((nextTruePingReport==null)||(now>nextTruePingReport.longValue()))
			{
				final long tickMillis=CharState.REAL_TICK_ADJUST_FACTOR*CMProps.getTickMillis();
				reporteds.put("system.nextTruePing", Long.valueOf((nextTruePingReport==null)?(now+tickMillis):(nextTruePingReport.longValue()+tickMillis)));
				if(supportables.containsKey("comm.tick")||supportables.containsKey("comm"))
				{
					if(CMSecurity.isDebugging(DbgFlag.TELNET))
						Log.debugOut("GMCP Sent: comm.tick { }");
					bout.write(Session.TELNETBYTES_GMCP_HEAD);
					bout.write("comm.tick { }".getBytes());
					bout.write(Session.TELNETBYTES_END_SB);
				}
			}
			final Long nextMedReport=reporteds.get("system.nextMedReport");
			if((nextMedReport==null)||(now>nextMedReport.longValue()))
			{
				reporteds.put("system.nextMedReport", Long.valueOf(now+(CMProps.getTickMillis()-1)));
				if(charSupported||supportables.containsKey("char.status"))
				{
					buf=possiblePingGmcp(session, reporteds, supportables, "char.status", reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			final Long nextGrpReport=reporteds.get("system.nextGrpReport");
			if((nextGrpReport==null)||(now>nextGrpReport.longValue()))
			{
				reporteds.put("system.nextGrpReport", Long.valueOf(now+(CMProps.getTickMillis()-1)));
				if(mob!=null)
				{
					if(supportables.containsKey("group"))
					{
						buf=possiblePingGmcp(session, reporteds, supportables, "group", reportables);
						if(buf!=null)
							bout.write(buf);
					}
				}
			}


			final Long nextEffReport=reporteds.get("system.nextEffReport");
			if((nextEffReport==null)||(now>nextEffReport.longValue()))
			{
				reporteds.put("system.nextEffReport", Long.valueOf(now+(CMProps.getTickMillis()-1)));
				if(mob!=null)
				{
					if(charSupported||supportables.containsKey("char.effects")||supportables.containsKey("char.effects.get"))
					{
						final Long lastEffectHash=reporteds.get("system.lastEffectHash");
						if((lastEffectHash==null)||(lastEffectHash.intValue()!=mob.numEffects()))
						{
							reporteds.put("system.lastEffectHash", Long.valueOf(mob.numEffects()));
							buf=possiblePingGmcp(session, reporteds, supportables, "char.effects.get", reportables);
							if(buf!=null)
								bout.write(buf);
						}
					}
				}
			}

			if(charSupported||supportables.containsKey("char.vitals"))
			{
				buf=possiblePingGmcp(session, reporteds, supportables, "char.vitals", reportables);
				if(buf!=null)
					bout.write(buf);
			}
			final Long nextLongReport=reporteds.get("system.nextLongReport");
			if((nextLongReport==null)||(now>nextLongReport.longValue()))
			{
				reporteds.put("system.nextLongReport", Long.valueOf(now+15996));
				if(charSupported||supportables.containsKey("char.worth"))
				{
					buf=possiblePingGmcp(session, reporteds, supportables, "char.worth", reportables);
					if(buf!=null)
						bout.write(buf);
				}
				if(charSupported||supportables.containsKey("char.maxstats"))
				{
					buf=possiblePingGmcp(session, reporteds, supportables, "char.maxstats", reportables);
					if(buf!=null)
						bout.write(buf);
				}
				if(charSupported||supportables.containsKey("char.base"))
				{
					buf=possiblePingGmcp(session, reporteds, supportables, "char.base", reportables);
					if(buf!=null)
						bout.write(buf);
				}
				if(charSupported||supportables.containsKey("char.statusvars"))
				{
					buf=possiblePingGmcp(session, reporteds, supportables, "char.statusvars", reportables);
					if(buf!=null)
						bout.write(buf);
				}
			}
			final byte[] roomStuff = invokeRoomChangeGmcp(session, reporteds, supportables, reportables);
			if(roomStuff != null)
				bout.write(roomStuff);
			if((reportables.size()>0)&&(!session.getClientTelnetMode(Session.TELNET_MSDP)))
			{
				List<Object> broken=null;
				synchronized(reportables)
				{
					Object newValue;
					for(final Entry<Object,Object> e : reportables.entrySet())
					{
						newValue=getMsdpComparable(session, (MSDPVariable)e.getKey());
						if(!e.getValue().equals(newValue))
						{
							reportables.put(e.getKey(),newValue);
							if(broken==null)
								broken=new LinkedList<Object>();
							broken.add(e.getKey());
						}
					}
				}
				if(broken!=null)
				{
					for(final Object var : broken)
					{
						final byte[] result = processMsdpSend(session,var.toString());
						if(result != null)
							bout.write(convertMsdpStreamToJSONString(result).getBytes());
					}
				}
			}
			return (bout.size()==0) ? null: bout.toByteArray();
		}
		catch(final java.io.IOException ioe)
		{
			if(CMSecurity.isDebugging(DbgFlag.TELNET))
				Log.errOut(ioe);
		}
		catch(final Throwable t)
		{
			Log.errOut(t);
		}
		return null;
	}

	@Override
	public byte[] stripTelnet(final byte[] buf)
	{
		boolean strip=false;
		final int num = buf.length;
		for(int i=0;i<num;i++)
		{
			if(buf[i] == (byte)Session.TELNET_IAC)
				strip=true;
		}
		if(!strip)
			return buf;
		final ByteArrayOutputStream bout = new ByteArrayOutputStream();
		int last=0;
		for(int i=0;i<num;i++)
		{
			if(buf[i] == (byte)Session.TELNET_IAC)
			{
				bout.write(buf,last,i-last);
				last=i+1;
				if(++i<num)
				{
					switch(buf[i])
					{
					case (byte)Session.TELNET_DO:
					case (byte)Session.TELNET_DONT:
					case (byte)Session.TELNET_WILL:
					case (byte)Session.TELNET_WONT:
						++i; // i is now on the offending code
						last=i+1;
						break;
					case (byte)Session.TELNET_SB:
						while(++i < num && (buf[i] != (byte)Session.TELNET_SE))
						{}
						last=(i<num)?i+1:num;
						break;
					default:
						if(buf[i] < 0)
							last=i+1;
						break;
					}
				}
			}
		}
		bout.write(buf,last,num-last);
		return bout.toByteArray();
	}

	@Override
	public byte[] stripLF(final byte[] buf)
	{
		boolean strip=false;
		final int num = buf.length;
		for(int i=0;i<num;i++)
		{
			if(buf[i] == (byte)10)
				strip=true;
		}
		if(!strip)
			return buf;
		final ByteArrayOutputStream bout = new ByteArrayOutputStream();
		int last=0;
		for(int i=0;i<num;i++)
		{
			if(buf[i] == 10)
			{
				bout.write(buf,last,i-last);
				last=i+1;
			}
		}
		bout.write(buf,last,num-last);
		return bout.toByteArray();
	}

	@Override
	public byte[] stripNonASCII(final byte[] buf)
	{
		boolean strip=false;
		final int num = buf.length;
		for(int i=0;i<num;i++)
		{
			if(buf[i] < 0)
				strip=true;
		}
		if(!strip)
			return buf;
		final ByteArrayOutputStream bout = new ByteArrayOutputStream();
		int last=0;
		for(int i=0;i<num;i++)
		{
			if(buf[i] < 0)
			{
				bout.write(buf,last,i-last);
				last=i+1;
			}
		}
		bout.write(buf,last,num-last);
		return bout.toByteArray();
	}

	@Override
	public byte[] stripANSI(final byte[] buf)
	{
		boolean strip=false;
		final int num = buf.length;
		for(int i=0;i<num;i++)
		{
			if(buf[i] == (byte)'\033')
				strip=true;
		}
		if(!strip)
			return buf;
		final ByteArrayOutputStream bout = new ByteArrayOutputStream();
		int last=0;
		for(int i=0;i<num-1;i++)
		{
			if((buf[i] == '\033') && (buf[i+1]=='['))
			{
				bout.write(buf,last,i-last);
				i++;
				while(++i<num && (buf[i] != 'm')&& (buf[i] != 'z'))
				{}
				last=i+1;
			}
		}
		bout.write(buf,last,num-last);
		return bout.toByteArray();
	}

	@Override
	public Map<String,Object> getMSSPPackage()
	{
		final Map<String,Object> pkg = new Hashtable<String, Object>();
		pkg.put("PLAYERS",Integer.toString(CMLib.sessions().numLocalOnline()));
		switch(CMProps.getIntVar(CMProps.Int.MUDSTATE))
		{
		case 0:
			pkg.put("STATUS","Alpha");
			break;
		case 1:
			pkg.put("STATUS","Closed Beta");
			break;
		case 2:
			pkg.put("STATUS","Open Beta");
			break;
		case 3:
			pkg.put("STATUS","Live");
			break;
		default:
			pkg.put("STATUS","Live");
			break;
		}

		MudHost host = null;
		if(CMLib.hosts().size()>0)
		{
			final List<String> ports = new ArrayList<String>();
			host = CMLib.hosts().get(0);
			for(int i=CMLib.hosts().size()-1;i>=0;i--)
				ports.add(Integer.toString(CMLib.hosts().get(i).getPublicPort()));
			pkg.put("PORT",ports.toArray(new String[ports.size()]));
		}
		pkg.put("NAME",CMProps.getVar(CMProps.Str.MUD_NAME));
		if(host != null)
		{
			final long uptime = (System.currentTimeMillis() / 1000) - CMLib.host().getUptimeSecs();
			pkg.put("UPTIME",Long.toString(uptime));
			pkg.put("HOSTNAME",host.getHost());
			if(Thread.currentThread() instanceof CWThread)
			{
				final String webServerPort=Integer.toString(((CWThread)Thread.currentThread()).getConfig().getHttpListenPorts()[0]);
				pkg.put("WEBSITE",("http://"+host.getHost()+":"+webServerPort));
			}
			else
				pkg.put("WEBSITE",host.geWebHostUrl());
			pkg.put("LANGUAGE",host.getLanguage());
			pkg.put("ICON", host.geWebHostUrl()+"images/cm.jpg");
		}
		pkg.put("CHARSET", CMProps.getVar(CMProps.Str.CHARSETINPUT));
		final List<String> intermuds = new ArrayList<String>(2);
		if(CMLib.intermud().isOnline(InterProto.I3))
			intermuds.add("I3");
		if(CMLib.intermud().isOnline(InterProto.IMC2))
			intermuds.add("IMC2");
		if(CMLib.intermud().isOnline(InterProto.Grapevine))
			intermuds.add("Grapevine");
		if(intermuds.size()>0)
			pkg.put("INTERMUD", intermuds.toArray(new String[intermuds.size()]));
		pkg.put("FAMILY","CoffeeMUD");
		pkg.put("CRAWL DELAY","-1");
		{
			int fy = CMProps.getIntVar(CMProps.Int.FIRSTCREATEDYEAR);
			if(fy <= 0)
			{
				final long statStartTime = CMLib.database().DBReadOldestStatMs();
				final Calendar cal = Calendar.getInstance();
				cal.setTimeInMillis(statStartTime);
				fy = cal.get(Calendar.YEAR);
				CMProps.setIntVar(CMProps.Int.FIRSTCREATEDYEAR, fy);
			}
			pkg.put("CREATED",Integer.toString(fy));
		}
		//pkg.put("DISCORD", "https://discord.gg/Q3KGzSs5");
		pkg.put("CONTACT",CMProps.getVar(CMProps.Str.ADMINEMAIL));
		pkg.put("EMAIL",CMProps.getVar(CMProps.Str.ADMINEMAIL));
		pkg.put("CODEBASE",("CoffeeMUD v"+CMProps.getVar(CMProps.Str.MUDVER)));
		pkg.put("GAMEPLAY","Adventure");
		pkg.put("AREAS",Integer.toString(CMLib.map().numAreas()));
		pkg.put("HELPFILES",Integer.toString(CMLib.help().getHelpFile().size()));
		pkg.put("MOBILES",Long.toString(CMClass.numPrototypes(CMClass.CMObjectType.MOB)));
		pkg.put("OBJECTS",Long.toString(CMClass.numPrototypes(CMClass.OBJECTS_ITEMTYPES)));
		pkg.put("GAMESYSTEM","Tick Based");
		pkg.put("ROOMS",Long.toString(CMLib.map().numRooms()));
		int numClasses = 0;
		if(!CMSecurity.isDisabled(CMSecurity.DisFlag.CLASSES))
			numClasses=CMLib.login().classQualifies(null, CMProps.getIntVar(CMProps.Int.MUDTHEME)&0x07).size();
		pkg.put("CLASSES",Long.toString(numClasses));
		int numRaces = 0;
		if(!CMSecurity.isDisabled(CMSecurity.DisFlag.RACES))
			numRaces=CMLib.login().raceQualifies(null, CMProps.getIntVar(CMProps.Int.MUDTHEME)&0x07).size();
		pkg.put("RACES",Long.toString(numRaces));
		pkg.put("SKILLS",Long.toString(CMLib.ableMapper().numMappedAbilities()));
		pkg.put("ANSI","1");
		pkg.put("XTERM 256 COLORS","1");
		pkg.put("XTERM TRUE COLORS","1");
		pkg.put("MCP","1");
		pkg.put("VT100","0");
		pkg.put("MCCP",(!CMSecurity.isDisabled(CMSecurity.DisFlag.MCCP)?"1":"0"));
		pkg.put("MSP",(!CMSecurity.isDisabled(CMSecurity.DisFlag.MSP)?"1":"0"));
		pkg.put("MXP",(!CMSecurity.isDisabled(CMSecurity.DisFlag.MXP)?"1":"0"));
		final Map<String,Object> xadded = new HashMap<String,Object>();
		for(final String xvar : CMParms.parseCommasSafe(CMProps.getVar(Str.MSXPVARS), true))
		{
			final int x = xvar.indexOf('=');
			if(x > 0)
			{
				final String var = xvar.substring(0,x).toUpperCase().trim();
				final String val = xvar.substring(x+1).trim();
				if(val.length()==0)
					pkg.remove(var);
				else
				if(xadded.containsKey(var))
				{
					Object o;
					if(xadded.get(var) instanceof String)
						o = new String[] {xadded.get(var).toString(), val };
					else
						o = CMParms.appendToArray((String[])xadded.get(var), new String[] {val});
					xadded.put(var,o);
				}
				else
					xadded.put(var,val);
			}
		}
		pkg.putAll(xadded);
		return pkg;
	}

	@Override
	public void tweet(final String str)
	{
		final String consumerKey = CMProps.getVar(CMProps.Str.TWITTER_OAUTHCONSUMERKEY);
		if((consumerKey == null)||(consumerKey.length()==0))
		{
			Log.errOut("Unable to tweet due to missing TWITTER_OAUTHCONSUMERKEY");
			return;
		}
		final String consumerSecret = CMProps.getVar(CMProps.Str.TWITTER_OAUTHCONSUMERSECRET);
		if((consumerSecret == null)||(consumerSecret.length()==0))
		{
			Log.errOut("Unable to tweet due to missing TWITTER_OAUTHCONSUMERSECRET");
			return;
		}
		final String accessToken = CMProps.getVar(CMProps.Str.TWITTER_OAUTHACCESSTOKEN);
		if((accessToken == null)||(accessToken.length()==0))
		{
			Log.errOut("Unable to tweet due to missing TWITTER_OAUTHACCESSTOKEN");
			return;
		}
		final String accessTokenSecret = CMProps.getVar(CMProps.Str.TWITTER_OAUTHACCESSTOKENSECRET);
		if((accessTokenSecret == null)||(accessTokenSecret.length()==0))
		{
			Log.errOut("Unable to tweet due to missing TWITTER_OAUTHACCESSTOKENSECRET");
			return;
		}

		final String REQUEST_URL = "https://api.twitter.com/2/tweets";
		final String body = "{\"text\":\"" + MiniJSON.toJSONString(str) + "\"}";
		final String uuid = UUID.randomUUID().toString().replaceAll("-", "");
		final Map<String, String> oauthParams = new HashMap<String, String>();
		oauthParams.put("oauth_consumer_key", consumerKey);
		oauthParams.put("oauth_token", accessToken);
		oauthParams.put("oauth_signature_method", "HMAC-SHA1");
		oauthParams.put("oauth_timestamp", String.valueOf(System.currentTimeMillis() / 1000));
		oauthParams.put("oauth_nonce", uuid);
		oauthParams.put("oauth_version", "1.0");

		HttpURLConnection connection = null;
		try
		{
			final Map<String, String> allParams = new HashMap<String, String>(oauthParams);
			final String[] sortedKeys = allParams.keySet().toArray(new String[0]);
			Arrays.sort(sortedKeys);
			final StringBuilder paramBuilder = new StringBuilder();
			for(final String key : sortedKeys)
			{
				if(paramBuilder.length() > 0)
					paramBuilder.append("&");
				paramBuilder.append(URLEncoder.encode(key, "UTF-8")).append("=")
					.append(URLEncoder.encode(allParams.get(key), "UTF-8"));
			}
			final String parameterString = paramBuilder.toString();
			final String baseString = "POST".toUpperCase()
					+ "&" + URLEncoder.encode(REQUEST_URL, "UTF-8")
					+ "&" + URLEncoder.encode(parameterString, "UTF-8");
			final String signingKey = URLEncoder.encode(consumerSecret, "UTF-8")
					+ "&" + URLEncoder.encode(accessTokenSecret, "UTF-8");
			final Mac mac = Mac.getInstance("HmacSHA1");
			final SecretKeySpec secretKey = new SecretKeySpec(signingKey.getBytes("UTF-8"), "HmacSHA1");
			mac.init(secretKey);
			final byte[] baseStringBytes = baseString.getBytes("UTF-8");
			final byte[] signatureBytes = mac.doFinal(baseStringBytes);
			final String signature = Base64.getEncoder().encodeToString(signatureBytes);

			final List<String> encodedParams = new ArrayList<String>();
			encodedParams.add("oauth_consumer_key=\"" + URLEncoder.encode(oauthParams.get("oauth_consumer_key"), "UTF-8") + "\"");
			encodedParams.add("oauth_token=\"" + URLEncoder.encode(oauthParams.get("oauth_token"), "UTF-8") + "\"");
			encodedParams.add("oauth_signature_method=\"" + URLEncoder.encode(oauthParams.get("oauth_signature_method"), "UTF-8") + "\"");
			encodedParams.add("oauth_timestamp=\"" + URLEncoder.encode(oauthParams.get("oauth_timestamp"), "UTF-8") + "\"");
			encodedParams.add("oauth_nonce=\"" + URLEncoder.encode(oauthParams.get("oauth_nonce"), "UTF-8") + "\"");
			encodedParams.add("oauth_version=\"" + URLEncoder.encode(oauthParams.get("oauth_version"), "UTF-8") + "\"");
			encodedParams.add("oauth_signature=\"" + URLEncoder.encode(signature, "UTF-8") + "\"");
			final String oauthHeader = "OAuth " + String.join(", ", encodedParams);

			final URL url = new URI(REQUEST_URL).toURL();
			connection = (HttpURLConnection)url.openConnection();
			connection.setRequestMethod("POST");
			connection.setRequestProperty("Authorization", oauthHeader);
			connection.setRequestProperty("Content-Type", "application/json");
			connection.setDoOutput(true);

			try (OutputStreamWriter writer = new OutputStreamWriter(connection.getOutputStream()))
			{
				writer.write(body);
				writer.flush();
			}
			final int responseCode = connection.getResponseCode();
			if(responseCode > 200)
			{
				final StringBuilder errorResponse = new StringBuilder();
				try (BufferedReader br = new BufferedReader(new InputStreamReader(connection.getErrorStream(), "UTF-8"))) {
					String line;
					while ((line = br.readLine()) != null) {
						errorResponse.append(line);
					}
				} catch (final Exception e) {
					Log.errOut("Failed to read error stream: " + e.getMessage());
				}
				Log.errOut("TWITTER HTTP " + responseCode + " Error: " + errorResponse.toString());
			}
		}
		catch(final Exception e)
		{
			Log.errOut(e);
		}
		finally
		{
			try
			{
				if(connection != null)
					connection.disconnect();
			}
			catch(final Exception e)
			{
			}
		}
	}

	private static enum LLM
	{
		OLLAMA("dev.langchain4j.model.ollama.OllamaChatModel",
				"dev.langchain4j.model.ollama.OllamaChatModel$OllamaChatModelBuilder",
				new String[] {"baseUrl", "modelName"}),
		ANTHROPIC("dev.langchain4j.model.anthropic.AnthropicChatModel",
				"dev.langchain4j.model.anthropic.AnthropicChatModel$AnthropicChatModelBuilder",
				new String[] {"apiKey"}),
		AZURE("dev.langchain4j.model.azure.AzureOpenAiChatModel",
				"dev.langchain4j.model.azure.AzureOpenAiChatModel$AzureOpenAiChatModelBuilder",
				new String[] {"endpoint","apiKey","deploymentName"}),
		DASHSCOPE("dev.langchain4j.model.qwen.QwenChatModel",
				"dev.langchain4j.model.qwen.QwenChatModel$QwenChatModelBuilder",
				new String[] {"apiKey"}),
		GITHUB("dev.langchain4j.model.github.GitHubModelsChatModel",
				"dev.langchain4j.model.github.GitHubModelsChatModel$GitHubModelsChatModelBuilder",
				new String[] {"gitHubToken","modelName"}),
		GEMINI("dev.langchain4j.model.googleai.GoogleAiGeminiChatModel",
				"dev.langchain4j.model.googleai.GoogleAiGeminiChatModel$GoogleAiGeminiChatModelBuilder",
				new String[] {"apiKey"}),
		VERTEXGEMINI("dev.langchain4j.model.vertexai.VertexAiGeminiChatModel",
				"dev.langchain4j.model.vertexai.VertexAiGeminiChatModel$VertexAiGeminiChatModelBuilder",
				new String[] {"project","location","modelName"}),
		VERTEXPALM2("dev.langchain4j.model.vertexai.VertexAiChatModel",
				"dev.langchain4j.model.vertexai.VertexAiChatModel$VertexAiChatModelBuilder",
				new String[] {"endpoint","location","publisher","project","modelName"}),
		HUGGINGFACE("dev.langchain4j.model.huggingface.HuggingFaceChatModel",
				"dev.langchain4j.model.huggingface.HuggingFaceChatModel$HuggingFaceChatModelBuilder",
				new String[] {"apiKey","modelId"}),
		JLAMA("dev.langchain4j.model.jlama.JlamaChatModel",
				"dev.langchain4j.model.jlama.JlamaChatModel$JlamaChatModelBuilder",
				new String[] {"modelPath"}),
		LOCALAI("dev.langchain4j.model.localai.LocalAiChatModel",
				"dev.langchain4j.model.localai.LocalAiChatModel$LocalAiChatModelBuilder",
				new String[] {"baseUrl","modelName"}),
		MISTRAL("dev.langchain4j.model.mistralai.MistralAiChatModel",
				"dev.langchain4j.model.mistralai.MistralAiChatModel$MistralAiChatModelBuilder",
				new String[] {"apiKey"}),
		OPENAI("dev.langchain4j.model.openai.OpenAiChatModel",
				"dev.langchain4j.model.openai.OpenAiChatModel$OpenAiChatModelBuilder",
				new String[] {"apiKey"}),
		ORACLEGENAI("dev.langchain4j.model.oracle.oci.genai.OciGenAiCohereChatModel",
				"dev.langchain4j.model.oracle.oci.genai.OciGenAiCohereChatModel$OciGenAiCohereChatModelBuilder",
				new String[] {"compartmentId"}),
		QIANFAN("dev.langchain4j.model.qianfan.QianfanChatModel",
				"dev.langchain4j.model.qianfan.QianfanChatModel$QianfanChatModelBuilder",
				new String[] {"apiKey","secretKey"}),
		CLOUDFLARE("dev.langchain4j.model.cloudflare.WorkersAiChatModel",
				"dev.langchain4j.model.cloudflare.WorkersAiChatModel$WorkersAiChatModelBuilder",
				new String[] {"accountId","apiToken","modelName"}),
		ZHIPUAI("dev.langchain4j.model.zhipuai.ZhipuAiChatModel",
				"dev.langchain4j.model.zhipuai.ZhipuAiChatModel$ZhipuAiChatModelBuilder",
				new String[] {"apiKey"}),
		BEDROCK_ANTHROPIC("dev.langchain4j.model.bedrock.BedrockAnthropicClaudeChatModel",
				"dev.langchain4j.model.bedrock.BedrockAnthropicClaudeChatModel$BedrockAnthropicClaudeChatModelBuilder",
				new String[] {}),
		BEDROCK_COHERE("dev.langchain4j.model.bedrock.BedrockCohereCommandChatModel",
				"dev.langchain4j.model.bedrock.BedrockCohereCommandChatModel$BedrockCohereCommandChatModelBuilder",
				new String[] {}),
		BEDROCK_LLAMA("dev.langchain4j.model.bedrock.BedrockLlama2ChatModel",
				"dev.langchain4j.model.bedrock.BedrockLlama2ChatModel$BedrockLlama2ChatModelBuilder",
				new String[] {}),
		COHERE("dev.langchain4j.model.cohere.CohereChatModel",
				"dev.langchain4j.model.cohere.CohereChatModel$CohereChatModelBuilder",
				new String[] {"apiKey"}),
		DEEPINFRA("dev.langchain4j.model.deepinfra.DeepInfraChatModel",
				"dev.langchain4j.model.deepinfra.DeepInfraChatModel$DeepInfraChatModelBuilder",
				new String[] {"apiKey"}),
		GROQ("dev.langchain4j.model.groq.GroqChatModel",
				"dev.langchain4j.model.groq.GroqChatModel$GroqChatModelBuilder",
				new String[] {"apiKey"}),
		IBM("dev.langchain4j.model.ibm.IbmChatModel",
				"dev.langchain4j.model.ibm.IbmChatModel$IbmChatModelBuilder",
				new String[] {"apiKey","modelId","projectId"}),
		NVIDIA("dev.langchain4j.model.nvidia.NvidiaChatModel",
				"dev.langchain4j.model.nvidia.NvidiaChatModel$NvidiaChatModelBuilder",
				new String[] {"apiKey"}),
		TOGETHERAI("dev.langchain4j.model.together.TogetherAiChatModel",
				"dev.langchain4j.model.together.TogetherAiChatModel$TogetherAiChatModelBuilder",
				new String[] {"apiKey","modelName"}),
		XINFERENCE("dev.langchain4j.model.xinference.XinferenceChatModel",
				"dev.langchain4j.model.xinference.XinferenceChatModel$XinferenceChatModelBuilder",
				new String[] {"baseUrl", "modelName"})
		;

		public String modelClass;
		public String builderClass;
		public String[] reqs;

		private LLM(final String modelClass, final String builderClass, final String[] reqs) {
			this.modelClass = modelClass;
			this.builderClass = builderClass;
			this.reqs = reqs;
		}
	}

	private Object initializeLLMSession(String cat)
	{
		if(cat == null)
			cat="";
		else
		if(cat.length()>0)
			cat=cat.trim().toUpperCase()+"_";
		Object llmModel = this.llmModels.get(cat);
		if(llmModel instanceof Long)
		{
			final Long l = (Long)llmModel;
			if(System.currentTimeMillis() < (l.longValue()+360000))
				return llmModel;
		}
		else
		if(llmModel != null)
			return llmModel;
		final String jarPath = CMProps.getVar(Str.LANGCHAIN4J_JAR_PATH);
		if(jarPath.length()==0)
		{
			final Long time = Long.valueOf(System.currentTimeMillis());
			this.llmModels.put(cat,time);
			return time;
		}
		System.setProperty("slf4j.internal.verbosity", "ERROR");
		final CMFile F = new CMFile(jarPath, null);
		if(!F.exists())
		{
			Log.errOut("LANGCHAIN4J jar file not found in "+jarPath);
			final Long time = Long.valueOf(System.currentTimeMillis());
			this.llmModels.put(cat,time);
			return time;
		}
		if(llmClassLoader == null)
		{
			final URL jarUrl;
			try
			{
				jarUrl = new URI("vfs:" + jarPath).toURL();
			}
			catch (final Exception e)
			{
				Log.errOut(e);
				final Long time = Long.valueOf(System.currentTimeMillis());
				this.llmModels.put(cat,time);
				return time;
			}
			llmClassLoader=new URLClassLoader(new URL[]{jarUrl});
		}
		LLM llmType = null;
		llmType = (LLM)CMath.s_valueOf(LLM.class, CMProps.getProp("LANGCHAIN4J_"+cat+"LLM_TYPE").toUpperCase().trim());
		if(llmType == null)
		{
			if(cat.length()==0)
				Log.errOut("LANGCHAIN4J_"+cat+"LLM_TYPE not correctly set in INI file. ");
			final Long time = Long.valueOf(System.currentTimeMillis());
			this.llmModels.put(cat,time);
			return time;
		}
		try
		{
			final Double TEMPERATURE = Double.valueOf(0.7);
			// Load LangChain4j classes dynamically
			final Class<?> ollamaChatModelBuilderClass = llmClassLoader.loadClass(llmType.builderClass);
			final Class<?> ollamaChatModelClass = llmClassLoader.loadClass(llmType.modelClass);
			final Method builderMethod = ollamaChatModelClass.getMethod("builder");
			final Object builder = builderMethod.invoke(null);
			try {
				final Method temperatureMethod = ollamaChatModelBuilderClass.getMethod("temperature", Double.class);
				temperatureMethod.invoke(builder, TEMPERATURE);
			} catch(final Exception e){}
			try {
				final Duration timeout = Duration.ofSeconds(DEFAULT_LLM_TIMEOUT_SECONDS.longValue());
				final Method timeoutMethod = ollamaChatModelBuilderClass.getMethod("timeout", timeout.getClass());
				timeoutMethod.invoke(builder, timeout);
			} catch(final Exception e){}
			for(final String method : llmType.reqs)
			{
				final String key = "LANGCHAIN4J_"+cat+method.toUpperCase().trim();
				final String value = CMProps.getProp(key);
				if(value == null)
				{
					Log.errOut(cat+key+" not correctly set in INI file. ");
					final Long time = Long.valueOf(System.currentTimeMillis());
					this.llmModels.put(cat,time);
					return time;
				}
				final Method baseUrlMethod = ollamaChatModelBuilderClass.getMethod(method, String.class);
				baseUrlMethod.invoke(builder, value);
			}
			final Map<String,PairList<Method,Object[]>> methodsFound = new HashMap<String,PairList<Method,Object[]>>();
			final Map<String,List<Method>> failedMethodsFound = new HashMap<String,List<Method>>();
			for(final Method m : ollamaChatModelBuilderClass.getMethods())
			{
				if(CMParms.contains(llmType.reqs, m.getName()))
					continue;
				final String key = "LANGCHAIN4J_"+cat+m.getName().toUpperCase().trim();
				final String value = CMProps.getProp(key);
				if((value != null)&&(value.length()>0))
				{
					if(!methodsFound.containsKey(key))
						methodsFound.put(key, new PairArrayList<Method,Object[]>());
					if(!failedMethodsFound.containsKey(key))
						failedMethodsFound.put(key, new ArrayList<Method>());
					final String[] strValues;
					if(m.getParameterCount()>0)
					{
						if(CMStrings.countChars(value, ',')<(m.getParameterCount()-1))
						{
							failedMethodsFound.get(key).add(m);
							continue;
						}
						strValues = CMParms.parseCommas(value,true).toArray(new String[0]);
					}
					else
					if(m.getParameterCount()==1)
						strValues = new String[] {value};
					else
						strValues = new String[0];

					final Object[] values = new Object[strValues.length];
					for(int s = 0; s<strValues.length;s++)
						values[s] = CMParms.castString(strValues[s], m.getParameterTypes()[s]);
					if(CMParms.contains(values, new Object[] {null}))
						failedMethodsFound.get(key).add(m);
					else
						methodsFound.get(key).add(new Pair<Method,Object[]>(m,values));
				}
			}
			for(final String cleanUpKey : methodsFound.keySet())
				if(methodsFound.get(cleanUpKey).size()>0)
					failedMethodsFound.remove(cleanUpKey);
			if(failedMethodsFound.size()>0)
			{
				for(final String failedKey : failedMethodsFound.keySet())
					Log.errOut(cat+failedKey+" not correctly set in INI file. Check argument count and type for casting.");
			}
			else
			for(final String key : methodsFound.keySet())
			{
				if(methodsFound.get(key).size()>0)
				{
					try {
						final Pair<Method,Object[]> p = methodsFound.get(key).get(0);
						p.first.invoke(builder, p.second);
					} catch(final Exception e){
						Log.errOut(key+": "+e.getMessage());
					}
				}
			}
			final Method buildMethod = ollamaChatModelBuilderClass.getMethod("build");
			llmModel = buildMethod.invoke(builder);
		} catch (final ClassNotFoundException e) {
			Log.errOut("LangChain4j classes not found: " + e.getMessage());
			llmModel = Long.valueOf(System.currentTimeMillis());
		} catch (final NoSuchMethodException e) {
			Log.errOut("Method not found: " + e.getMessage());
			llmModel = Long.valueOf(System.currentTimeMillis());
		}
		catch(final Exception e)
		{
			Log.errOut(e);
			llmModel = Long.valueOf(System.currentTimeMillis());
		}
		this.llmModels.put(cat, llmModel);
		return llmModel;
	}

	@Override
	public boolean isLLMInstalled(final String cat)
	{
		Object llmModel = initializeLLMSession(cat);
		if(!(llmModel instanceof Long))
			return true;
		llmModel = initializeLLMSession("");
		return (!(llmModel instanceof Long));
	}

	protected Object buildCMRagRetreiver() throws Exception
	{
		try
		{
			Object retriever = Resources.getResource("LANGCHAIN4J_ARCHON_RETRIEVER");
			if(retriever != null)
				return retriever;
			final String url = CMProps.getProp("LANGCHAIN4J_BASEURL");
			if(url == null)
			{
				Log.warnOut("LANGCHAIN4J_BASEURL not set in INI file. LLM Archon disabled.");
				return null;
			}
			//final Class<?> fileSystemDocumentLoaderClass = llmClassLoader.loadClass("dev.langchain4j.data.document.loader.FileSystemDocumentLoader");
			//final Method loadDocumentsRecursivelyMethod = fileSystemDocumentLoaderClass.getMethod("loadDocumentsRecursively", Path.class);
			//final Method loadDocumentMethod = fileSystemDocumentLoaderClass.getMethod("loadDocument", Path.class);
			//@SuppressWarnings("unchecked")
			//final List<Object> documents = (List<Object>) loadDocumentsRecursivelyMethod.invoke(fileSystemDocumentLoaderClass, new File("resources"+File.separator+"help").toPath());
			//allDocuments.addAll(documents);
			//final Class<?> documentClass = llmClassLoader.loadClass("dev.langchain4j.data.document.Document");
			//final Method fromMethod = documentClass.getMethod("from", String.class);  // Or use the overload with Metadata if needed

			final List<Object> allDocuments = new ArrayList<Object>();
			/**
				LLM_ADMIN_RAGS=\
					/guides/ArchonGuide.html,\
					/guides/Features.html,\
					/guides/GameBuildersGuide.html
			for(final String ragF : CMProps.getListFileStringList(ListFile.LLM_ADMIN_RAGS))
			{
				final CMFile F = new CMFile(ragF,null);
				if(F.exists())
					allDocuments.add(fromMethod.invoke(documentClass, F.textUnformatted().toString()));
			}
			 */

			final Class<?> documentSplittersClass = llmClassLoader.loadClass("dev.langchain4j.data.document.splitter.DocumentSplitters");
			final Method recursiveSplitterMethod = documentSplittersClass.getMethod("recursive", int.class, int.class);
			final Object splitter = recursiveSplitterMethod.invoke(documentSplittersClass, Integer.valueOf(500), Integer.valueOf(100));

			final Method splitAllMethod = splitter.getClass().getMethod("splitAll", List.class);
			@SuppressWarnings("unchecked")
			final List<Object> segments = (List<Object>) splitAllMethod.invoke(splitter, allDocuments);

			final Class<?> ollamaEmbeddingModelClass = llmClassLoader.loadClass("dev.langchain4j.model.ollama.OllamaEmbeddingModel");
			final Class<?> ollamaEmbeddingModelBuilderClass = llmClassLoader.loadClass("dev.langchain4j.model.ollama.OllamaEmbeddingModel$OllamaEmbeddingModelBuilder");
			final Method builderMethod = ollamaEmbeddingModelClass.getMethod("builder");
			final Object builder = builderMethod.invoke(ollamaEmbeddingModelClass);

			final Method baseUrlMethod = ollamaEmbeddingModelBuilderClass.getMethod("baseUrl", String.class);
			baseUrlMethod.invoke(builder, url);

			final Method modelNameMethod = ollamaEmbeddingModelBuilderClass.getMethod("modelName", String.class);
			modelNameMethod.invoke(builder, "nomic-embed-text:latest");

			final Method buildMethod = ollamaEmbeddingModelBuilderClass.getMethod("build");
			final Object embeddingModel = buildMethod.invoke(builder);

			final Class<?> responseClass = llmClassLoader.loadClass("dev.langchain4j.model.output.Response");
			final Method embedAllMethod = embeddingModel.getClass().getMethod("embedAll", List.class);
			final Object embedResponse = embedAllMethod.invoke(embeddingModel, segments);
			final Method contentMethod = responseClass.getMethod("content");
		    @SuppressWarnings("rawtypes")
			final List embeddings = (List)contentMethod.invoke(embedResponse);

			final Class<?> inMemoryEmbeddingStoreClass = llmClassLoader.loadClass("dev.langchain4j.store.embedding.inmemory.InMemoryEmbeddingStore");
			final Constructor<?> storeConstructor = inMemoryEmbeddingStoreClass.getConstructor();
			final Object embeddingStore = storeConstructor.newInstance();

			final Method addAllMethod = inMemoryEmbeddingStoreClass.getMethod("addAll", List.class, List.class);
			addAllMethod.invoke(embeddingStore, embeddings, segments);

			final Class<?> embeddingStoreRetrieverClass = llmClassLoader.loadClass("dev.langchain4j.rag.content.retriever.EmbeddingStoreContentRetriever");
			final Method retrieverBuilderMethod = embeddingStoreRetrieverClass.getMethod("builder");
			final Object retrieverBuilder = retrieverBuilderMethod.invoke(embeddingStoreRetrieverClass);
			final Method retrieverStoreMethod = retrieverBuilder.getClass().getMethod("embeddingStore",llmClassLoader.loadClass("dev.langchain4j.store.embedding.EmbeddingStore"));
			retrieverStoreMethod.invoke(retrieverBuilder,embeddingStore);
			final Method retrieverModelMethod = retrieverBuilder.getClass().getMethod("embeddingModel",llmClassLoader.loadClass("dev.langchain4j.model.embedding.EmbeddingModel"));
			retrieverModelMethod.invoke(retrieverBuilder,embeddingModel);
			final Method retrieverBuildMethod = retrieverBuilder.getClass().getMethod("build");
			retriever = retrieverBuildMethod.invoke(retrieverBuilder);
			Resources.submitResource("LANGCHAIN4J_ARCHON_RETRIEVER", retriever);
			return retriever;
		}
		catch(final Exception e)
		{
			Log.errOut(e);
		}
		return null;
	}

	@Override
	public LLMSession createLLMSession(final String[] categories, final String personality, final Integer maxMsgs)
	{
		for(final String cat : categories)
		{
			final LLMSession session = createLLMSession(cat, personality, maxMsgs);
			if(session != null)
				return session;
		}
		return createLLMSession("", personality, maxMsgs);
	}

	private LLMSession createLLMSession(final String llmCategory, final String personality, final Integer maxMsgs)
	{
		final Object llmModel = initializeLLMSession(llmCategory);
		if(llmModel instanceof Long)
			return null;
		try
		{
			final Integer MAX_MSGS = (maxMsgs!=null)?maxMsgs:Integer.valueOf(10);
			final Class<?> messageWindowChatMemoryClass = llmClassLoader.loadClass("dev.langchain4j.memory.chat.MessageWindowChatMemory");
			final Method chatMemBuilderMethod = messageWindowChatMemoryClass.getMethod("builder");
			final Object memBuilder = chatMemBuilderMethod.invoke(null);
			final Method maxMessagesMethod = memBuilder.getClass().getMethod("maxMessages", Integer.class);
			final Method chatMemBuildMethod = memBuilder.getClass().getMethod("build");
			maxMessagesMethod.invoke(memBuilder, MAX_MSGS);
			final Object memory = chatMemBuildMethod.invoke(memBuilder);
			final Class<?> aiServicesClass = llmClassLoader.loadClass("dev.langchain4j.service.AiServices");
			final Method aiBuilderMethod = aiServicesClass.getMethod("builder", Class.class);
			final Object aiBuilder = aiBuilderMethod.invoke(null, LLMSession.class);
			final Class<?> aiBuilderClass = aiBuilder.getClass();
			final Class<?> chatModelClass = llmClassLoader.loadClass("dev.langchain4j.model.chat.ChatModel");
			final Class<?> chatMemoryClass = llmClassLoader.loadClass("dev.langchain4j.memory.ChatMemory");
			final Method chatModelMethod = aiBuilderClass.getMethod("chatModel", chatModelClass);
			chatModelMethod.setAccessible(true);
			final Method chatMemoryMethod = aiBuilderClass.getMethod("chatMemory", chatMemoryClass);
			chatMemoryMethod.setAccessible(true);
			final Method aiBuildMethod = aiBuilderClass.getMethod("build");
			aiBuildMethod.setAccessible(true);
			chatModelMethod.invoke(aiBuilder, llmModel);
			chatMemoryMethod.invoke(aiBuilder, memory);
			final LLMSession ss = (LLMSession)aiBuildMethod.invoke(aiBuilder);
			final Class<?> chatMessageClass = llmClassLoader.loadClass("dev.langchain4j.data.message.ChatMessage");
			final Method messagesMethod = chatMemoryClass.getMethod("messages");
			final Method clearMethod = chatMemoryClass.getMethod("clear");
			final Method addMethod = chatMemoryClass.getMethod("add", chatMessageClass);
			return new LLMSession()
			{
				final LLMSession ai = ss;
				private volatile String p = personality;
				private final Object chatMemory = memory;
				private final int maxMsgs = MAX_MSGS.intValue();
				private final AtomicBoolean busy = new AtomicBoolean(false);
				private final int timeoutSecs = DEFAULT_LLM_TIMEOUT_SECONDS.intValue();
				
				@Override
				public int getTimeoutSeconds()
				{
					return timeoutSecs;
				}
				
				@Override
				public String chat(final String msg)
				{
					try
					{
						busy.set(true);
						final List<?> currentMessages = (List<?>)messagesMethod.invoke(chatMemory);
						if (!currentMessages.isEmpty()
						&&(currentMessages.size() >= maxMsgs - 1))
						{
							final Object systemMsg = currentMessages.get(0);
							clearMethod.invoke(chatMemory);
							addMethod.invoke(chatMemory, systemMsg);
							for (int i = 3; i < currentMessages.size(); i++)
								addMethod.invoke(chatMemory, currentMessages.get(i));
						}
						final String finalMsg = (p==null)?msg:(p + " " + msg);
						p=null;
						String respStr;
						try
						{
							respStr = ai.chat(finalMsg);
						}
						catch(final Exception e)
						{
							Log.errOut(e);
							respStr = "LLM Error: "+e.getMessage();
						}
						final StringBuffer resp = new StringBuffer(respStr);
						CMStrings.dikufyLineEndings(resp);
						CMStrings.normalizeCharacters(resp);
						if((resp.length()>2)
						&&(resp.charAt(0)=='\"')
						&&(resp.indexOf("\"",1)==resp.length()-1))
						{
							resp.deleteCharAt(resp.length()-1);
							resp.deleteCharAt(0);
						}
						return resp.toString();
					}
					catch(final Exception e)
					{
						Log.errOut(e);
						return L("Something went wrong. Ask the admins to check the log.");
					}
					finally
					{
						busy.set(false);
					}
				}
				@Override
				public boolean isChatting()
				{
					return busy.get();
				}

			};
		}
		catch (final ClassNotFoundException e)
		{
			Log.errOut("LangChain4j classes not found: " + e.getMessage());
			final Long time = Long.valueOf(System.currentTimeMillis());
			this.llmModels.put(llmCategory,time);
			return null;
		}
		catch (final NoSuchMethodException e)
		{
			Log.errOut("Method not found: " + e.getMessage());
			final Long time = Long.valueOf(System.currentTimeMillis());
			this.llmModels.put(llmCategory,time);
			return null;
		}
		catch(final Exception e)
		{
			Log.errOut(e);
			final Long time = Long.valueOf(System.currentTimeMillis());
			this.llmModels.put(llmCategory,time);
			return null;
		}
	}

	protected static final Map<String,Long> handed = new HashMap<String,Long>();
	protected static final long ACK_MS = 10000;
	protected static final Map<String,HandOver> handOvers = new LinkedHashMap<String,HandOver>();
	protected static final Map<String,List<HandOver>> handQueues = new HashMap<String,List<HandOver>>();
	protected static final IdentityHashMap<Environmental,String> foreignNames = new IdentityHashMap<Environmental,String>();
	protected static final long LINK_MS = 30 * 60000;
	protected static final Map<String,Link> links = new ExpireHashMap<String,Link>(LINK_MS);
	protected static final java.util.Set<MOB> inertCopies = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<MOB,Boolean>());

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
				if(isInert(fol))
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
				if(!here(mob.location()))
				{
					Log.debugOut("MPCP/Foreign", "left the doorway " + ((room==null)?"null":room.roomID()) + "; not transferring '" + mob.Name() + "'");
					return;
				}
				CMLib.threads().scheduleRunnable(this, RETRY_MS);
				return;
			}
			launched = true;
			Log.debugOut("MPCP/Foreign", "launching " + System.identityHashCode(this) + " " + mob.Name() + " over=" + over);
			if(room != null)
			{
				final Set<MOB> sent = new HashSet<MOB>();
				sent.add(mob);
				final List<MOB> pack = new ArrayList<MOB>(mob.numFollowers());
				for(final Enumeration<Pair<MOB,Short>> f = mob.followers(); f.hasMoreElements(); )
				{
					final MOB fol = f.nextElement().first;
					if((fol != null) && (fol != mob) && (!fol.isPlayer()) && (!fol.amDestroyed())
					&& (!isInert(fol)))
						pack.add(fol);
				}
				for(final MOB fol : pack)
					requestForeignTransfer(fol, host, port, room, sent);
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

	protected static class HandOver
	{
		protected final Environmental		E;
		protected final String				host;
		protected final int					port;
		protected final String				seq;
		protected final MOB					carrier;
		protected final MiniJSON.JSONObject	doc;
		protected volatile boolean			acked	= false;
		protected volatile String			name	= null;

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
				Log.errOut("TransferRoom", "'" + H.E.name() + "' could not leave " + key + "; no session to the proxy is available.");
			synchronized(handQueues)
			{
				handOvers.remove(H.seq);
				final List<HandOver> q = handQueues.get(key);
				if(q != null)
					q.remove(H);
			}
		}
	}

	public static void receivedAck(final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException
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

	protected static String transferID(final Environmental E)
	{
		return transferIDOf(E);
	}

	public boolean sendForeign(final Environmental E, final Room foreignRoom, final Room home, final String host, final int port)
	{
		if((E == null) || (host == null) || (host.length() == 0) || (port <= 0))
			return false;
		if((E instanceof MOB) && ((MOB)E).isPlayer())
		{
			final MOB M = (MOB)E;
			if(M.session() == null)
				return false;
			CMLib.threads().scheduleRunnable(new Runnable()
			{
				public void run()
				{
					new PlayerTransfer(M, foreignRoom, home, host, port).run();
				}
			}, 100);
			return true;
		}
		return requestForeignTransfer(E, host, port, foreignRoom, new HashSet<MOB>(), null);
	}

	protected static boolean requestForeignTransfer(final Environmental E, final String host, final int port, final Room foreignRoom, final Set<MOB> sent)
	{
		return requestForeignTransfer(E, host, port, foreignRoom, sent, null);
	}

	protected static boolean requestForeignTransfer(final Environmental E, final String host, final int port, final Room foreignRoom, final Set<MOB> sent, final MOB carrierHint)
	{
		if((E == null) || (host.length()==0) || (port <= 0))
			return false;
		if(isInert((E instanceof MOB) ? (MOB)E : null))
			return true;
		if(E instanceof MOB)
		{
			final MOB M = (MOB)E;
			final Rideable ride = M.riding();
			if((ride instanceof Boardable) && (ride.Name().equalsIgnoreCase(M.Name())) && (ride != E))
			{
				if(sent.add(M))
					requestForeignTransfer((Environmental)ride, host, port, foreignRoom, sent, carrierHint);
				return true;
			}
		}
		final String handKey = (transferIDOf(E).toLowerCase() + "|" + host + ":" + port + "|" + ((foreignRoom == null) ? "" : foreignRoom.roomID()));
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
		doc.put("foreign_room", ((foreignRoom == null) ? "" : foreignRoom.roomID()));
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
			final Link L = linkOf(host, port, transferID(mount), mount.Name(), (mount instanceof Rideable));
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
			carrier = carrierFor(E, carrierHint, host, port);
		try
		{
			Log.debugOut("MPCP/Foreign", "handing over " + CMClass.classID(E) + " '" + E.Name() + "'" 
						+ " follow=" + (doc.containsKey("foreign_follow")?doc.getCheckedString("foreign_follow"):"") 
						+ " ridden=" + (doc.containsKey("foreign_ridden")?doc.getCheckedString("foreign_ridden"):"") 
						+ " id=" + (doc.containsKey("foreign_id")?doc.getCheckedString("foreign_id"):"") 
						+ " room=" + ((foreignRoom == null) ? "" : foreignRoom.roomID()) + " carrier=" + ((carrier==null)?"nobody":carrier.Name()) 
						+ " to " + host + ":" + port);
		}
		catch(final MiniJSON.MJSONException e)
		{
			Log.errOut("MPCP/Foreign", e);
		}

		if(E instanceof Rideable)
		{
			final Link L = linkOf(host, port, transferID(E), E.Name(), true);
			if((L != null) && (carrier != null) && (((Rider)carrier).riding() == E))
				L.rider = carrier;
		}
		if(carrier != null)
		{
			final Link L = linkOf(host, port, transferID(E), E.Name(), (E instanceof Rideable));
			if(L != null)
				L.carrier = carrier;
		}
		handItOver(E, host, port, seq, carrier, doc);
		if((E instanceof MOB) && (!sent.add((MOB)E)))
			return true;
		if(E instanceof Rider)
		{
			final Rideable ridden = ((Rider)E).riding();
			if((ridden instanceof Environmental)
			&&(!(ridden instanceof MOB) || (!((MOB)ridden).isPlayer())))
				requestForeignTransfer((Environmental)ridden, host, port, foreignRoom, sent);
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
				requestForeignTransfer(fol, host, port, foreignRoom, sent);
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
					requestForeignTransfer(M, host, port, foreignRoom, sent, carrier);
			}
			for(final MOB M : aboard)
			{
				if(M.isPlayer())
					sendPlayerLater(M, host, port);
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
				{
					final MOB M = (MOB)rider;
					final Rideable ride = M.riding();
					if((ride instanceof Boardable) && (ride.Name().equalsIgnoreCase(M.Name())))
					{
						if(ride != E)
							requestForeignTransfer((Environmental)ride, host, port, foreignRoom, sent, carrier);
						continue;
					}
					riders.add(rider);
				}
			}
			for(final Rider rider : riders)
				requestForeignTransfer((Environmental)rider, host, port, foreignRoom, sent, carrier);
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

	protected static void sendPlayerLater(final MOB mob, final String host, final int port)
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
				while(handsPending(host, port) && (System.currentTimeMillis() < deadline))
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
						new Pair<String,Integer>(host, Integer.valueOf(port)));
			}
		}, 100);
	}

	public static Room aboardRoom(final Room R, final MiniJSON.JSONObject doc) throws MiniJSON.MJSONException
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

	public static boolean putAboardTie(final MiniJSON.JSONObject doc, final Environmental E, final String host, final int port)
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

	protected static MOB carrierFor(final Environmental E, final MOB hint, final String host, final int port)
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
				final Link L = linkOf(host, port, transferID(mount), mount.Name(), (mount instanceof Rideable));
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
					final MOB sentBy = carrierFor((Environmental)rider, null, host, port);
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

	private static String roomOf(final Environmental E)
	{
		final Room R = CMLib.map().roomLocation(E);
		return (R == null) ? "" : R.roomID();
	}

	protected static ForeignRoom holder = null;

	protected static Room hold(final Environmental E, final Room beside)
	{
		if(holder == null)
			holder = (ForeignRoom)CMClass.getLocale("ForeignRoom");
		if((holder.getArea() == null) && (beside != null) && (beside.getArea() != null))
			holder.setArea(beside.getArea());
		if(E instanceof MOB)
			((MOB)E).setLocation(holder);
		else
		if(E instanceof Item)
			holder.addItem((Item)E);
		return holder;
	}

	protected static void handedOver(final MOB mob)
	{
		if(mob.amDestroyed()||mob.location()==null||mob.isPlayer())
			return;
		mob.basePhyStats().setRejuv(PhyStats.NO_REJUV);
		final MOB leader = mob.amFollowing();
		final int order = (leader == null) ? -1 : leader.fetchFollowerOrder(mob);
		MOB copy = null;
		if((leader != null) && (!leader.amDestroyed()))
		{
			copy = (MOB)mob.copyOf();
			copy.setMiscText(mob.text());
			copy.basePhyStats().setRejuv(PhyStats.NO_REJUV);
			copy.phyStats().setRejuv(PhyStats.NO_REJUV);
			hold(copy, mob.location());
			mob.setFollowing(null);
		}
		mob.destroy();
		if((leader != null) && (copy != null) && (!leader.amDestroyed()))
		{
			copy.setFollowing(null);
			leader.addFollower(copy, order);
			inertCopies.add(copy);
		}
	}

	protected static void dropForeignCopy(final MOB leader, final MOB arrived)
	{
		for(int f=leader.numFollowers()-1;f>=0;f--)
		{
			final MOB fol = leader.fetchFollower(f);
			if((fol == null) || (fol == arrived))
				continue;
			if((!CMClass.classID(fol).equalsIgnoreCase(CMClass.classID(arrived)))
			|| (!fol.Name().equalsIgnoreCase(arrived.Name())))
				continue;
			if((!isInert(fol)) || isInert(arrived))
				continue;
			inertCopies.remove(fol);
			leader.delFollower(fol);
			if(!fol.amDestroyed())
				fol.destroy();
		}
	}


	public static List<MOB> detachForeignCopies(final MOB M)
	{
		final List<MOB> copies=new ArrayList<MOB>();
		if(M == null)
			return copies;
		for(int f=M.numFollowers()-1;f>=0;f--)
		{
			final MOB fol=M.fetchFollower(f);
			if((fol != null) && isInert(fol))
			{
				M.delFollower(fol);
				copies.add(0, fol);
			}
		}
		return copies;
	}

	public static void reattachForeignCopies(final MOB M, final List<MOB> copies)
	{
		if((M == null) || (copies == null))
			return;
		for(final MOB fol : copies)
			M.addFollower(fol, -1);
	}

	public static void makeReal(final MOB M)
	{
		if(M == null)
			return;
		inertCopies.remove(M);
		if(M.location() instanceof ForeignRoom)
			M.setLocation(null);
	}

	protected static boolean isInert(final MOB M)
	{
		if(M == null)
			return false;
		if(inertCopies.contains(M))
			return true;
		if(M.location() instanceof ForeignRoom)
			return true;
		return (M.location() == null) && (!M.isPlayer());
	}

	public static boolean isForeignCopy(final MOB M)
	{
		return isInert(M);
	}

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


	public static String transferID(final Environmental E, final String host, final int port)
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

	public static void registerArrival(final Environmental E, final String host, final int port, final MiniJSON.JSONObject doc)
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

	public static boolean putMountTie(final MiniJSON.JSONObject doc, final Environmental E, final String host, final int port)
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

	public static void linkArrival(final Room R, final Environmental E, final String host, final int port,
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
					dropForeignCopy((MOB)leader, (MOB)E);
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
