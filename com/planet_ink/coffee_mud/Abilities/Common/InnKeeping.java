package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.interfaces.*;
import com.planet_ink.coffee_mud.Areas.interfaces.*;
import com.planet_ink.coffee_mud.Behaviors.interfaces.*;
import com.planet_ink.coffee_mud.CharClasses.interfaces.*;
import com.planet_ink.coffee_mud.Commands.interfaces.*;
import com.planet_ink.coffee_mud.Common.interfaces.*;
import com.planet_ink.coffee_mud.Exits.interfaces.*;
import com.planet_ink.coffee_mud.Items.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.*;
import com.planet_ink.coffee_mud.Libraries.interfaces.XMLLibrary.*;
import com.planet_ink.coffee_mud.Locales.interfaces.*;
import com.planet_ink.coffee_mud.MOBS.interfaces.*;
import com.planet_ink.coffee_mud.Races.interfaces.*;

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
public class InnKeeping extends Merchant
{
	@Override
	public String ID()
	{
		return "InnKeeping";
	}

	public InnKeeping()
	{
		super();
		super.whatIsSoldMask = 0;
		addSoldType(ShopKeeper.DEAL_INNKEEPER);
	}

	private final static String	localizedName	= CMLib.lang().L("Inn Keeping");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "INNKEEP", "INNKEEPING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	private enum Action
	{
		OPEN,
		LIST,
		REMOVE
	}

	@Override
	public int usageType()
	{
		return Ability.USAGE_MOVEMENT;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_INDIFFERENT;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ECONOMIC;
	}

	protected boolean				open	= false;
	protected Map<String, InnLease>	leases	= null;

	protected final static Expirable	EXPIRED	= new Expirable()
	{
		@Override
		public boolean isExpired()
		{
			return true;
		}
	};

	protected static class InnLease implements Expirable
	{
		protected final String	tenantName;
		protected final String	keyCode;
		protected final long	expiresAt;
		protected volatile LandTitle	title;
		protected final String	innkeeperName;
		protected final String	roomID;

		protected InnLease(final String tenantName, final String keyCode, final long expiresAt, final LandTitle title, final String innkeeperName, final String roomID)
		{
			this.tenantName = tenantName;
			this.keyCode = keyCode;
			this.expiresAt = expiresAt;
			this.title = title;
			this.innkeeperName = innkeeperName;
			this.roomID = roomID;
		}

		@Override
		public boolean isExpired()
		{
			if(System.currentTimeMillis() >= expiresAt)
				return true;
			LandTitle T = title;
			if((T == null)&&(roomID != null))
			{
				final Room R = CMLib.map().getRoom(roomID);
				if(R != null)
					T = CMLib.law().getLandTitle(R);
				if(T != null)
					title = T;
			}
			if(T == null)
				return true;
			if((T.getOwnerName() == null)||(T.getOwnerName().length() == 0))
				return true;
			return !innkeeperName.equalsIgnoreCase(T.getOwnerName());
		}

		protected long remainingMillis()
		{
			final long remain = expiresAt - System.currentTimeMillis();
			return (remain > 0) ? remain : 0;
		}
	}

	protected static class RentalKey
	{
		protected final Item	keyI;
		protected final String	keyName;
		protected final String	keyCode;
		protected final String	roomID;
		protected final double	priceD;

		protected RentalKey(final Item keyI, final String keyName, final String keyCode, final String roomID, final double priceD)
		{
			this.keyI = keyI;
			this.keyName = keyName;
			this.keyCode = keyCode;
			this.roomID = roomID;
			this.priceD = priceD;
		}
	}

	protected Map<String, InnLease> getLeases()
	{
		final MOB mob = (invoker instanceof MOB) ? (MOB)invoker : ((affected instanceof MOB) ? (MOB)affected : null);
		if(mob != null)
		{
			final Ability baseA = mob.fetchAbility(ID());
			if((baseA instanceof InnKeeping)&&(baseA != this))
			{
				final InnKeeping base = (InnKeeping)baseA;
				if(base.leases == null)
				{
					synchronized(base)
					{
						if(base.leases == null)
							base.leases = (leases != null) ? leases : new SHashtable<String, InnLease>();
					}
				}
				leases = base.leases;
				return leases;
			}
		}
		if(leases == null)
		{
			synchronized(this)
			{
				if(leases == null)
					leases = new SHashtable<String, InnLease>();
			}
		}
		return leases;
	}

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Shop and leases XML/colh=XML).. ])";
	}

	@Override
	public String text()
	{
		final String rawShop = super.text();
		final StringBuilder shopXml = new StringBuilder();
		int pos = 0;
		while(pos < rawShop.length())
		{
			final int invStart = rawShop.indexOf("<INV>", pos);
			if(invStart < 0)
			{
				shopXml.append(rawShop.substring(pos));
				break;
			}
			final int invEnd = rawShop.indexOf("</INV>", invStart);
			if(invEnd < 0)
			{
				shopXml.append(rawShop.substring(pos));
				break;
			}
			shopXml.append(rawShop.substring(pos, invStart));
			String block = rawShop.substring(invStart, invEnd + 6);
			if(block.indexOf("<ICLASS>StdInnKey</ICLASS>") >= 0)
			{
				final int numStart = block.indexOf("<INUM>");
				final int numEnd = block.indexOf("</INUM>", numStart);
				if((numStart >= 0)&&(numEnd > numStart))
					block = block.substring(0, numStart) + "<INUM>1</INUM>" + block.substring(numEnd + 7);
			}
			shopXml.append(block);
			pos = invEnd + 6;
		}
		final StringBuilder str = new StringBuilder(shopXml.toString());
		final Map<String, InnLease> map = getLeases();
		str.append("<ILEASES>");
		for(final Map.Entry<String, InnLease> entry : map.entrySet())
		{
			final InnLease lease = entry.getValue();
			if((lease == null)||lease.isExpired())
				continue;
			str.append("<ILEASE>");
			str.append(CMLib.xml().convertXMLtoTag("IROOM", entry.getKey()));
			str.append(CMLib.xml().convertXMLtoTag("ITENANT", lease.tenantName));
			str.append(CMLib.xml().convertXMLtoTag("IKEY", lease.keyCode));
			str.append(CMLib.xml().convertXMLtoTag("IEXP", lease.expiresAt));
			str.append(CMLib.xml().convertXMLtoTag("IINNK", lease.innkeeperName));
			str.append("</ILEASE>");
		}
		str.append("</ILEASES>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		super.setMiscText(text);
		final Map<String, InnLease> newLeases = new SHashtable<String, InnLease>();
		if((text != null)&&(text.length() > 0))
		{
			final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text);
			if(xmlV != null)
			{
				final List<XMLTag> leasesV = CMLib.xml().getContentsFromPieces(xmlV, "ILEASES");
				if(leasesV != null)
				{
					for(final XMLTag tag : leasesV)
					{
						if((tag == null)||(tag.contents() == null))
							continue;
						final String roomID = tag.getValFromPieces("IROOM");
						final String tenant = tag.getValFromPieces("ITENANT");
						final String keyCode = tag.getValFromPieces("IKEY");
						final String expStr = tag.getValFromPieces("IEXP");
						final String innk = tag.getValFromPieces("IINNK");
						if((roomID == null)||(tenant == null)||(keyCode == null)||(expStr == null)||(innk == null))
							continue;
						final Room R = CMLib.map().getRoom(roomID);
						final LandTitle T = (R != null) ? CMLib.law().getLandTitle(R) : null;
						final InnLease lease = new InnLease(tenant, keyCode, CMath.s_long(expStr), T, innk, roomID);
						if((T != null)&&(!lease.isExpired()))
							T.addTenant(tenant, lease);
						newLeases.put(roomID, lease);
					}
				}
			}
		}
		leases = newLeases;
	}

	@Override
	protected boolean isActive(final MOB mob)
	{
		if(!open)
			return false;
		return super.isActive(mob);
	}

	protected boolean roomHasLock(final Room R, final String keyCode)
	{
		if((R == null)||(keyCode == null)||(keyCode.length() == 0))
			return false;
		for(final int dir : Directions.DIRECTIONS_ALL_CODES)
		{
			final Exit E=R.getExitInDir(dir);
			if((E != null)
			&&(E.hasALock())
			&&(E.keyName() != null)
			&&(E.keyName().equals(keyCode)))
				return true;
		}
		return false;
	}

	protected String timeRemaining(final long millis)
	{
		final long tickMs = CMProps.getTickMillis();
		long ticksPerHour = CMProps.getTicksPerMudHour();
		if((tickMs <= 0)||(ticksPerHour <= 0))
			return L("a very short time");
		final long totalTicks = millis / tickMs;
		final long hours = totalTicks / ticksPerHour;
		final long minutes = ((totalTicks % ticksPerHour) * 60) / ticksPerHour;
		if(hours > 0)
		{
			if(minutes > 0)
				return L("@x1 hour(s) and @x2 minute(s)", String.valueOf(hours), String.valueOf(minutes));
			return L("@x1 hour(s)", String.valueOf(hours));
		}
		return L("@x1 minute(s)", String.valueOf(Math.max(1, minutes)));
	}

	protected boolean isMyKey(final InnKey K)
	{
		final ShopKeeper SK = K.getInnkeeper();
		if(SK == null)
			return false;
		if((SK == this)||(SK == affected))
			return true;
		return SK.ID().equals(ID());
	}

	protected boolean roomOwnedBy(final MOB mob, final String roomID)
	{
		if((mob == null)||(roomID == null)||(roomID.length() == 0))
			return false;
		final Room R = CMLib.map().getRoom(roomID);
		final LandTitle T = (R != null) ? CMLib.law().getLandTitle(R) : null;
		return (T != null) && (T.getOwnerName() != null) && (mob.Name().equalsIgnoreCase(T.getOwnerName()));
	}

	protected boolean canLeaseTo(final InnKey K, final MOB renter)
	{
		final String roomID = K.getRoomID();
		if(roomID.length() == 0)
			return true;
		final InnLease lease = getLeases().get(roomID);
		if((lease == null)||lease.isExpired())
			return true;
		return lease.tenantName.equalsIgnoreCase(renter.Name());
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected)))
		&&(msg.targetMinor() == CMMsg.TYP_BUY)
		&&(msg.source() instanceof MOB)
		&&(msg.tool() instanceof InnKey)
		&&(isActive(merchantM)))
		{
			final InnKey K = (InnKey)msg.tool();
			if(K.getRoomID().length() > 0)
			{
				if(!roomOwnedBy(merchantM, K.getRoomID()))
				{
					msg.source().tell(L("That room is no longer available for rent."));
					return false;
				}
				if(!canLeaseTo(K, msg.source()))
				{
					msg.source().tell(L("That room is already rented to someone else."));
					return false;
				}
			}
		}
		return super.okMessage(myHost, msg);
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&(msg.sourceMinor() == CMMsg.TYP_GET)
		&&(msg.source() instanceof MOB)
		&&(msg.target() instanceof InnKey)
		&&((msg.tool() == merchantM)||(msg.tool() == affected))
		&&(isActive(merchantM)))
		{
			final InnKey K = (InnKey)msg.target();
			if((K.getRoomID().length() > 0)&&isMyKey(K))
			{
				final MOB renter = msg.source();
				if((renter != null)&&(renter != merchantM))
				{
					final String roomID = K.getRoomID();
					if(!canLeaseTo(K, renter))
						renter.tell(L("That room is already rented to someone else."));
					else
					if(!roomOwnedBy(merchantM, roomID))
						renter.tell(L("That room is no longer available for rent."));
					else
					{
						final Room R = CMLib.map().getRoom(roomID);
						final LandTitle T = (R != null) ? CMLib.law().getLandTitle(R) : null;
						final long duration = CMProps.getIntVar(CMProps.Int.TICKSPERMUDDAY) * CMProps.getTickMillis();
						final long now = System.currentTimeMillis();
						final InnLease oldLease = getLeases().get(roomID);
						final long baseTime = ((oldLease != null)&&(!oldLease.isExpired())&&(oldLease.tenantName.equalsIgnoreCase(renter.Name()))) ? oldLease.expiresAt : now;
						if(T!=null)
						{
							final InnLease lease = new InnLease(renter.Name(), K.getKey(), baseTime + duration, T, merchantM.Name(), roomID);
							T.addTenant(renter.Name(), lease);
							getLeases().put(roomID, lease);
							if(R!=null)
							{
								renter.tell(L("You have rented @x1 for @x2.", R.displayText(renter), timeRemaining(lease.remainingMillis())));
								if(merchantM != renter)
									merchantM.tell(L("@x1 has rented @x2.", renter.Name(), R.displayText(merchantM)));
							}
						}
					}
				}
			}
		}
		else
		if((merchantM != null)
		&&((msg.targetMinor() == CMMsg.TYP_GIVE)||(msg.targetMinor() == CMMsg.TYP_SELL))
		&&(msg.tool() instanceof InnKey)
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected)))
		&&(msg.source() instanceof MOB))
		{
			final InnKey K = (InnKey)msg.tool();
			if(K.getRoomID().length() > 0)
			{
				final MOB renter = msg.source();
				boolean another = false;
				for(int i = 0; i < renter.numItems(); i++)
				{
					final Item I = renter.getItem(i);
					if((I != K)&&(I instanceof InnKey))
					{
						final InnKey K2 = (InnKey)I;
						if((K2.getRoomID().equals(K.getRoomID()))
						&&(K2.getKey().equals(K.getKey()))
						&&isMyKey(K2))
						{
							another = true;
							break;
						}
					}
				}
				if(!another)
				{
					final String roomID = K.getRoomID();
					final Map<String, InnLease> map = getLeases();
					final InnLease lease = map.get(roomID);
					if((lease == null)||lease.keyCode.equals(K.getKey()))
					{
						final String tenant = (lease != null) ? lease.tenantName : renter.Name();
						final Room R = CMLib.map().getRoom(roomID);
						final LandTitle T = (R != null) ? CMLib.law().getLandTitle(R) : null;
						if((T != null)&&(tenant != null)&&(tenant.length() > 0))
							T.addTenant(tenant, EXPIRED);
						if(lease != null)
							map.remove(roomID);
					}
				}
			}
		}
		else
			super.executeMsg(myHost, msg);
	}

	@Override
	protected boolean skipMerchantInvoke()
	{
		return true;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final Ability eff = mob.fetchEffect(ID());
		final String first = (commands.size() == 0) ? "" : commands.get(0);
		if(first.equalsIgnoreCase("stop"))
		{
			if(!(eff instanceof InnKeeping))
			{
				commonTelL(mob, "Your inn is not open for business.");
				return false;
			}
			final InnKeeping stopIE = (InnKeeping)eff;
			if(!stopIE.open)
			{
				commonTelL(mob, "Your inn is already closed.");
				return true;
			}
			stopIE.open = false;
			for(final Enumeration<Ability> a = mob.effects(); a.hasMoreElements();)
			{
				final Ability A = a.nextElement();
				if((A instanceof ShopKeeper)&&(!A.ID().equals(ID())))
				{
					mob.delEffect(A);
					mob.addPriorityEffect(A);
					break;
				}
			}
			mob.recoverPhyStats();
			commonTelL(mob, "You close your inn to new renters.");
			return true;
		}
		final InnKeeping IE = (eff instanceof InnKeeping) ? (InnKeeping)eff : null;
		Action action = null;
		RentalKey rentalKey = null;
		String removeName = null;
		if(commands.size() == 0)
		{
			if((IE != null)&&(IE.open)&&(IE.isActive(mob)))
			{
				commonTelL(mob, "Your inn is already open for business.");
				return true;
			}
			action = Action.OPEN;
		}
		else
		if(first.equalsIgnoreCase("list"))
		{
			if((IE == null)||(!IE.open))
			{
				commonTelL(mob, "Your inn is not open for business yet.");
				return false;
			}
			if(commands.size() == 1)
			{
				final Map<String, InnLease> map = IE.getLeases();
				synchronized(map)
				{
					int shown = 0;
					for(final Iterator<Map.Entry<String, InnLease>> i = map.entrySet().iterator(); i.hasNext();)
					{
						final Map.Entry<String, InnLease> entry = i.next();
						final InnLease lease = entry.getValue();
						if((lease == null)||lease.isExpired())
						{
							i.remove();
							continue;
						}
						final Room R = CMLib.map().getRoom(entry.getKey());
						final String roomName = (R != null) ? R.displayText(mob) : entry.getKey();
						mob.tell(L("@x1 is rented to @x2 for @x3.", roomName, lease.tenantName, IE.timeRemaining(lease.remainingMillis())));
						shown++;
					}
					if(shown == 0)
						mob.tell(L("You have no rooms rented out right now."));
				}
				return true;
			}
			if(commands.size() < 3)
			{
				commonTelL(mob, "Use INNKEEP LIST <KEY NAME> <PRICE> to rent out a room key.");
				return false;
			}
			final String priceStr = commands.get(commands.size()-1);
			double priceD = CMath.s_double(priceStr);
			if(priceD <= 0.0)
			{
				final long numberCoins = CMLib.english().parseNumPossibleGold(mob, priceStr);
				if(numberCoins > 0)
				{
					final String currency = CMLib.english().parseNumPossibleGoldCurrency(mob, priceStr);
					final double denom = CMLib.english().parseNumPossibleGoldDenomination(mob, currency, priceStr);
					if(denom > 0.0)
						priceD = CMath.mul(numberCoins, denom);
				}
			}
			if(priceD <= 0.0)
			{
				commonTelL(mob, "'@x1' is not a price.", priceStr);
				return false;
			}
			final List<String> keyWords = new ArrayList<String>(commands.subList(1, commands.size()-1));
			final String keyName = CMParms.combine(keyWords, 0);
			final Item keyI = mob.fetchItem(null, Wearable.FILTER_ANY, keyName);
			if(keyI == null)
			{
				commonFaiL(mob, commands, "You don't seem to be carrying '@x1'.", keyName);
				return false;
			}
			if(!(keyI instanceof DoorKey))
			{
				commonFaiL(mob, commands, "'@x1' is not a key.", keyName);
				return false;
			}
			if(keyI instanceof InnKey)
			{
				commonFaiL(mob, commands, "'@x1' is already an inn key.", keyName);
				return false;
			}
			final String keyCode = ((DoorKey)keyI).getKey();
			if((keyCode == null)||(keyCode.length() == 0))
			{
				commonFaiL(mob, commands, "'@x1' does not open any lock.", keyName);
				return false;
			}
			Room targetRoom = null;
			final Room here = mob.location();
			if(here != null)
			{
				final Area hereA = here.getArea();
				if(hereA != null)
				{
					for(final Enumeration<Room> r = hereA.getCompleteMap(); r.hasMoreElements();)
					{
						final Room R = r.nextElement();
						if(R == null)
							continue;
						final LandTitle T = CMLib.law().getLandTitle(R);
						if((T != null)
						&&(mob.Name().equalsIgnoreCase(T.getOwnerName()))
						&&IE.roomHasLock(R, keyCode))
						{
							targetRoom = R;
							break;
						}
					}
				}
			}
			if(targetRoom == null)
			{
				for(final Enumeration<Area> a = CMLib.map().areas(); a.hasMoreElements();)
				{
					final Area A = a.nextElement();
					if((A == null)||((here != null)&&(A == here.getArea())))
						continue;
					for(final Enumeration<Room> r = A.getCompleteMap(); r.hasMoreElements();)
					{
						final Room R = r.nextElement();
						if(R == null)
							continue;
						final LandTitle T = CMLib.law().getLandTitle(R);
						if((T != null)
						&&(mob.Name().equalsIgnoreCase(T.getOwnerName()))
						&&IE.roomHasLock(R, keyCode))
						{
							targetRoom = R;
							break;
						}
					}
					if(targetRoom != null)
						break;
				}
			}
			if(targetRoom == null)
			{
				commonFaiL(mob, commands, "You don't own a locked room that '@x1' opens.", keyName);
				return false;
			}
			rentalKey = new RentalKey(keyI, keyName, keyCode, CMLib.map().getExtendedRoomID(targetRoom), priceD);
			action = Action.LIST;
		}
		else
		if(first.equalsIgnoreCase("remove"))
		{
			if((IE == null)||(!IE.open))
			{
				commonTelL(mob, "Your inn is not open for business yet.");
				return false;
			}
			if(commands.size() < 2)
			{
				commonTelL(mob, "Remove which key from your list?");
				return false;
			}
			final String keyName = CMParms.combine(commands, 1);
			for(final Iterator<Environmental> i = IE.getShop().getStoreInventory(); i.hasNext();)
			{
				final Environmental E = i.next();
				if((E instanceof InnKey)
				&&((E.name().equalsIgnoreCase(keyName))||CMLib.english().containsString(E.name(), keyName)))
				{
					removeName = keyName;
					break;
				}
			}
			if(removeName == null)
			{
				commonFaiL(mob, commands, "You have no '@x1' up for rent.", keyName);
				return false;
			}
			action = Action.REMOVE;
		}
		else
		{
			commonTelL(mob, "Innkeep what? Enter \"innkeep\", \"innkeep list\", \"innkeep list <key name> <price>\", \"innkeep remove <key name>\", or \"innkeep stop\".");
			return false;
		}
		final Room R = mob.location();
		if(R == null)
			return false;
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		final CMMsg msg;
		if(action == Action.OPEN)
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> open(s) <S-HIS-HER> inn for business."));
		else
		if((action == Action.LIST)&&(rentalKey!=null))
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> put(s) @x1 up for rent for @x2.", rentalKey.keyName, CMLib.beanCounter().nameCurrencyShort(mob, rentalKey.priceD)));
		else
			msg = CMClass.getMsg(mob, mob, this, auto ? CMMsg.MASK_ALWAYS : CMMsg.MSG_HANDS, auto ? "" : L("<S-NAME> remove(s) @x1 from <S-HIS-HER> inn.", removeName));
		if(success)
		{
			if(R.okMessage(mob, msg))
			{
				R.send(mob, msg);
				if(action == Action.OPEN)
				{
					final Ability openEff = mob.fetchEffect(ID());
					final InnKeeping openIE;
					if(openEff instanceof InnKeeping)
						openIE = (InnKeeping)openEff;
					else
					{
						openIE = (InnKeeping)this.copyOf();
						openIE.open = false;
					}
					openIE.open = true;
					if(mob.fetchEffect(ID()) == null)
						mob.addEffect(openIE);
					openIE.makeActive(mob);
					mob.recoverPhyStats();
					commonTelL(mob, "You open your inn for business.");
				}
				else
				if((action == Action.LIST)&&(rentalKey!=null))
				{
					final Item newKey = CMClass.getItem("StdInnKey");
					newKey.setName(rentalKey.keyI.name());
					if((rentalKey.keyI.displayText() != null)&&(rentalKey.keyI.displayText().length() > 0))
						newKey.setDisplayText(rentalKey.keyI.displayText());
					String desc = rentalKey.keyI.description();
					if((desc == null)||(desc.trim().length() == 0))
						desc = L("A key to a room at the inn.");
					else
						desc = desc.trim();
					desc = desc + " " + L("Give the key to @x1 when you leave.", mob.name());
					newKey.setDescription(desc);
					newKey.setMaterial(rentalKey.keyI.material());
					newKey.setBaseValue(Math.max(1, (int)Math.round(rentalKey.priceD)));
					((DoorKey)newKey).setKey(rentalKey.keyCode);
					((InnKey)newKey).setRoomID(rentalKey.roomID);
					newKey.recoverPhyStats();
					if(IE!=null)
						IE.getShop().addStoreInventory(newKey, 1, -1);
					commonTelL(mob, "You are now renting '@x1' for @x2.", newKey.name(), CMLib.beanCounter().nameCurrencyShort(mob, rentalKey.priceD));
				}
				else
				{
					Environmental E = (IE!=null)?IE.getShop().removeStock(removeName, mob):null;
					String removedName = removeName;
					while((E != null)&&(IE!=null))
					{
						removedName = E.name();
						if(E instanceof Item)
							E.destroy();
						E = IE.getShop().removeStock(removeName, mob);
					}
					commonTelL(mob, "@x1 has been removed from your list.", removedName);
				}
			}
		}
		else
			return beneficialVisualFizzle(mob, mob, auto ? "" : L("<S-NAME> can't seem to get <S-HIS-HER> inn in order."));
		return success;
	}
}
