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
import com.planet_ink.coffee_mud.MOBS.interfaces.Librarian.CheckedOutRecord;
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

public class Rentaling extends Merchant implements Librarian
{
	@Override
	public String ID()
	{
		return "Rentaling";
	}

	private final static String	localizedName	= CMLib.lang().L("Rentaling");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "RENTAL" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public String miscTextFormat()
	{
		return "([XML(prompt=Shop and rental XML/colh=XML).. ])";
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
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ECONOMIC;
	}

	protected final List<CheckedOutRecord>	records			= new LinkedList<CheckedOutRecord>();
	protected final Map<String, Double>		rentalRates		= new TreeMap<String, Double>(String.CASE_INSENSITIVE_ORDER);
	protected int							minOverdueDays	= Librarian.DEFAULT_MIN_OVERDUE_DAYS;
	protected int							maxOverdueDays	= Librarian.DEFAULT_MAX_OVERDUE_DAYS;
	protected int							maxBorrowed		= Librarian.DEFAULT_MAX_BORROWED;
	protected String						contributorMask	= "";

	@Override
	public String text()
	{
		final StringBuilder str = new StringBuilder(super.text());
		str.append("<RENTALING>");
		for(final CheckedOutRecord rec : records)
		{
			str.append("<RECORD ITEM=\"").append(CMLib.xml().parseOutAngleBrackets(rec.itemName))
				.append("\" PLAYER=\"").append(CMLib.xml().parseOutAngleBrackets(rec.playerName))
				.append("\" DUEDATE=\"").append(rec.mudDueDateMs)
				.append("\" RECLAIMDATE=\"").append(rec.mudReclaimDateMs)
				.append("\" CHARGES=\"").append(rec.charges).append("\" />");
		}
		for(final Map.Entry<String, Double> entry : rentalRates.entrySet())
		{
			str.append("<RATE ITEM=\"").append(CMLib.xml().parseOutAngleBrackets(entry.getKey()))
				.append("\" RATE=\"").append(entry.getValue()).append("\" />");
		}
		str.append("</RENTALING>");
		return str.toString();
	}

	@Override
	public void setMiscText(final String text)
	{
		final int x = (text == null) ? -1 : text.lastIndexOf("<RENTALING>");
		final String shopXML = (text == null) ? "" : ((x >= 0) ? text.substring(0, x) : text);
		super.setMiscText(shopXML);
		records.clear();
		rentalRates.clear();
		if(x < 0)
			return;
		final List<XMLTag> xmlV = CMLib.xml().parseAllXML(text.substring(x));
		if(xmlV == null)
			return;
		final List<XMLTag> entries = CMLib.xml().getContentsFromPieces(xmlV, "RENTALING");
		if(entries == null)
			return;
		for(final XMLTag entry : entries)
		{
			if(entry.tag().equalsIgnoreCase("RECORD"))
			{
				final CheckedOutRecord rec = new CheckedOutRecord();
				rec.itemName = CMLib.xml().restoreAngleBrackets(entry.getParmValue("ITEM"));
				rec.playerName = CMLib.xml().restoreAngleBrackets(entry.getParmValue("PLAYER"));
				rec.mudDueDateMs = CMath.s_long(entry.getParmValue("DUEDATE"));
				rec.mudReclaimDateMs = CMath.s_long(entry.getParmValue("RECLAIMDATE"));
				rec.charges = CMath.s_double(entry.getParmValue("CHARGES"));
				records.add(rec);
			}
			else
			if(entry.tag().equalsIgnoreCase("RATE"))
			{
				final String itemName = CMLib.xml().restoreAngleBrackets(entry.getParmValue("ITEM"));
				final double rate = CMath.s_double(entry.getParmValue("RATE"));
				if((itemName != null)&&(itemName.length() > 0)&&(rate > 0.0))
					rentalRates.put(itemName, Double.valueOf(rate));
			}
		}
	}

	@Override
	public boolean doISellThis(final Environmental thisThang)
	{
		return (thisThang instanceof Item);
	}

	@Override
	protected boolean skipMerchantInvoke()
	{
		return true;
	}

	@Override
	public double getOverdueCharge()
	{
		return 0.0;
	}

	@Override
	public void setOverdueCharge(final double charge)
	{
	}

	@Override
	public double getDailyOverdueCharge()
	{
		return 0.0;
	}

	@Override
	public void setDailyOverdueCharge(final double charge)
	{
	}

	@Override
	public double getOverdueChargePct()
	{
		return 0.0;
	}

	@Override
	public void setOverdueChargePct(final double pct)
	{
	}

	@Override
	public double getDailyOverdueChargePct()
	{
		return 0.0;
	}

	@Override
	public void setDailyOverdueChargePct(final double pct)
	{
	}

	@Override
	public int getMinOverdueDays()
	{
		return minOverdueDays;
	}

	@Override
	public void setMinOverdueDays(final int days)
	{
		minOverdueDays = days;
	}

	@Override
	public int getMaxOverdueDays()
	{
		return maxOverdueDays;
	}

	@Override
	public void setMaxOverdueDays(final int days)
	{
		maxOverdueDays = days;
	}

	@Override
	public int getMaxBorrowed()
	{
		return maxBorrowed;
	}

	@Override
	public void setMaxBorrowed(final int items)
	{
		maxBorrowed = items;
	}

	@Override
	public String libraryChain()
	{
		if(affected != null)
			return L("The @x1 Rental Shop", affected.Name());
		return L("Unknown Rental Shop");
	}

	@Override
	public void setLibraryChain(final String name)
	{
	}

	@Override
	public String contributorMask()
	{
		return contributorMask;
	}

	@Override
	public void setContributorMask(final String mask)
	{
		contributorMask = mask;
	}

	@Override
	public CoffeeShop getBaseLibrary()
	{
		return getShop();
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&(isActive(merchantM))
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected))))
		{
			if((msg.targetMinor() == CMMsg.TYP_BUY)
			||(msg.targetMinor() == CMMsg.TYP_SELL)
			||(msg.targetMinor() == CMMsg.TYP_VALUE))
			{
				msg.source().tell(merchantM, msg.tool(), null, L("I'm not buyin or sellin here; I only rent things."));
				return false;
			}
			if(msg.targetMinor() == CMMsg.TYP_BORROW)
			{
				if((!(msg.tool() instanceof Item))||(msg.tool() instanceof Coins))
				{
					msg.source().tell(merchantM, msg.tool(), null, L("What do you want to rent?"));
					return false;
				}
				final Item rentalI = (Item)msg.tool();
				if((!doISellThis(rentalI))
				||((rentalI instanceof ClanItem)&&(msg.source().getClanRole(((ClanItem)rentalI).clanID()) == null)))
				{
					msg.source().tell(merchantM, rentalI, null, L("That's not for rent."));
					return false;
				}
				if(!getShop().doIHaveThisInStock("$"+rentalI.Name()+"$", null))
				{
					msg.source().tell(merchantM, rentalI, null, L("I don't have that for rent."));
					return false;
				}
				if(msg.source().Name().equalsIgnoreCase(merchantM.Name()))
				{
					msg.source().tell(merchantM, rentalI, null, L("You can't rent from yourself."));
					return false;
				}
				int rentedCount = 0;
				for(final CheckedOutRecord rec : records)
				{
					if(rec.playerName.equalsIgnoreCase(msg.source().Name()))
						rentedCount++;
				}
				if(rentedCount >= getMaxBorrowed())
				{
					msg.source().tell(merchantM, rentalI, null, L("You may only rent @x1 items at a time.", "" + getMaxBorrowed()));
					return false;
				}
				for(final CheckedOutRecord rec : records)
				{
					if(rec.playerName.equalsIgnoreCase(msg.source().Name())
					&& rec.itemName.equalsIgnoreCase(rentalI.Name()))
					{
						msg.source().tell(merchantM, rentalI, null, L("You already rented one of those."));
						return false;
					}
				}
				final Double rateObj = rentalRates.get(rentalI.Name());
				if((rateObj == null)||(rateObj.doubleValue() <= 0.0))
				{
					msg.source().tell(merchantM, rentalI, null, L("That's not for rent."));
					return false;
				}
				final String currency = CMLib.beanCounter().getCurrency(merchantM);
				if(CMLib.beanCounter().getTotalAbsoluteValue(msg.source(), currency) < rateObj.doubleValue())
				{
					msg.source().tell(merchantM, rentalI, null, L("You can't afford the first day's rent on that."));
					return false;
				}
				if(!rentalI.okMessage(myHost, msg))
					return false;
				return true;
			}
		}
		return super.okMessage(myHost, msg);
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM = deriveMerchant(msg.source());
		if((merchantM != null)
		&&((msg.amITarget(merchantM))||(msg.amITarget(affected))))
		{
			if(msg.targetMinor() == CMMsg.TYP_BORROW)
			{
				if(msg.tool() instanceof Item)
				{
					final MOB borrowerM = msg.source();
					final Item old = (Item)msg.tool();
					final String oldName = old.Name();
					final Double rateObj = rentalRates.get(oldName);
					if((rateObj != null)&&(rateObj.doubleValue() > 0.0))
					{
						final TimeClock clock = CMLib.time().localClock(affected);
						final long millisPerMudDay = ((clock == null) ? 24 : clock.getHoursInDay()) * CMProps.getMillisPerMudHour();
						final long now = System.currentTimeMillis();
						final double dailyRate = rateObj.doubleValue();
						final long maxDays = Math.max(1L, (long)Math.floor((old.value() * 10.0) / dailyRate));
						final List<Environmental> items = getShop().removeSellableProduct("$"+oldName+"$", borrowerM);
						if(items.size() == 0)
							return;
						final CheckedOutRecord rec = new CheckedOutRecord();
						rec.playerName = borrowerM.Name();
						rec.itemName = oldName;
						rec.charges = dailyRate;
						rec.mudDueDateMs = now + millisPerMudDay;
						rec.mudReclaimDateMs = now + (millisPerMudDay * maxDays);
						records.add(rec);
						final String currency = CMLib.beanCounter().getCurrency(merchantM);
						CMLib.beanCounter().subtractMoney(borrowerM, currency, dailyRate);
						CMLib.beanCounter().addMoney(merchantM, currency, dailyRate);
						borrowerM.tell(merchantM, old, null, L("There ya go! That's @x1 per day.", CMLib.beanCounter().nameCurrencyShort(merchantM, dailyRate)));
						final Room locationR = CMLib.map().roomLocation(affected);
						for(final Environmental E : items)
						{
							if(E instanceof Item)
							{
								final Item I = (Item)E;
								if(locationR != null)
								{
									locationR.addItem(I, ItemPossessor.Expire.Player_Drop);
									final CMMsg msg2 = CMClass.getMsg(borrowerM, I, this, CMMsg.MSG_GET, null);
									if(locationR.okMessage(borrowerM, msg2))
										locationR.send(borrowerM, msg2);
								}
							}
						}
					}
					return;
				}
			}
			else
			if((msg.targetMinor() == CMMsg.TYP_GIVE)
			||(msg.targetMinor() == CMMsg.TYP_DEPOSIT))
			{
				if((msg.tool() instanceof Item)&&(!(msg.tool() instanceof Coins)))
				{
					final MOB returnerM = msg.source();
					final Item returnedI = (Item)msg.tool();
					CheckedOutRecord rec = null;
					for(final CheckedOutRecord r : records)
					{
						if(r.itemName.equalsIgnoreCase(returnedI.Name())
						&&(r.playerName.equalsIgnoreCase(returnerM.Name())
							||((returnerM.amFollowing() != null)&&r.playerName.equalsIgnoreCase(returnerM.amFollowing().Name()))))
						{
							rec = r;
							break;
						}
					}
					if(rec != null)
					{
						if(returnerM.isMine(returnedI))
							returnerM.delItem(returnedI);
						if(merchantM.isMine(returnedI))
							merchantM.delItem(returnedI);
						records.remove(rec);
						final Double rate = rentalRates.get(rec.itemName);
						if(rate != null)
							getShop().addStoreInventory(returnedI, 1, (int)Math.round(rate.doubleValue()));
						returnerM.tell(merchantM, returnedI, null, L("Thank you for returning @x1.", returnedI.name()));
						return;
					}
				}
			}
			else
			if(msg.targetMinor() == CMMsg.TYP_LIST)
			{
				final MOB viewerM = msg.source();
				final StringBuilder str = new StringBuilder("");
				final Iterator<Environmental> i = getShop().getStoreInventory();
				while(i.hasNext())
				{
					final Environmental E = i.next();
					if(E instanceof Item)
					{
						final Item I = (Item)E;
						if((doISellThis(I))
						&&((!(I instanceof ClanItem))||(viewerM.getClanRole(((ClanItem)I).clanID()) != null)))
						{
							final Double rate = rentalRates.get(I.Name());
							if((rate != null)&&(rate.doubleValue() > 0.0))
								str.append(L("@x1 rents for @x2 per day.\n\r", I.name(), CMLib.beanCounter().nameCurrencyShort(viewerM, rate.doubleValue())));
						}
					}
				}
				for(final CheckedOutRecord rec : records)
				{
					if(rec.itemName.length() > 0)
						str.append(L("@x1 is currently rented to @x2.\n\r", rec.itemName, rec.playerName));
				}
				if(str.length() == 0)
					str.append(L("Nothing is for rent right now."));
				viewerM.tell(str.toString());
				return;
			}
		}
		super.executeMsg(myHost, msg);
	}
	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(!super.tick(ticking, tickID))
			return false;
		if((tickID != Tickable.TICKID_MOB)||(records.size() == 0))
			return true;
		final MOB merchantM = deriveMerchant(null);
		if(merchantM == null)
			return true;
		final TimeClock clock = CMLib.time().localClock(affected);
		final long millisPerMudDay = ((clock == null) ? 24 : clock.getHoursInDay()) * CMProps.getMillisPerMudHour();
		final long now = System.currentTimeMillis();
		final String currency = CMLib.beanCounter().getCurrency(merchantM);
		final List<CheckedOutRecord> finished = new ArrayList<CheckedOutRecord>();
		for(final CheckedOutRecord rec : records)
		{
			if((rec.itemName.length() > 0)&&(now >= rec.mudDueDateMs))
			{
				final Double rateObj = rentalRates.get(rec.itemName);
				if(rateObj != null)
				{
					final long elapsed = now - rec.mudDueDateMs;
					final long remaining = Math.max(0L, (rec.mudReclaimDateMs - rec.mudDueDateMs) / millisPerMudDay);
					final long chargeDays = (elapsed <= 0L) ? 0L : Math.min((elapsed + (millisPerMudDay - 1L)) / millisPerMudDay, remaining);
					final MOB renterM = CMLib.players().getPlayerAllHosts(rec.playerName);
					if(chargeDays > 0L)
					{
						final double charge = rateObj.doubleValue() * chargeDays;
						rec.charges += charge;
						final long newDue = rec.mudDueDateMs + (millisPerMudDay * chargeDays);
						rec.mudDueDateMs = (newDue > rec.mudReclaimDateMs) ? rec.mudReclaimDateMs : newDue;
						if((renterM != null)
						&&(CMLib.beanCounter().getTotalAbsoluteValue(renterM, currency) >= charge))
						{
							CMLib.beanCounter().subtractMoney(renterM, currency, charge);
							CMLib.beanCounter().addMoney(merchantM, currency, charge);
						}
						else
						{
							CMLib.beanCounter().adjustDebt(rec.playerName, merchantM.Name(), charge, "Rentaling", 0.0, rec.mudDueDateMs);
							if(renterM != null)
								renterM.tell(L("You have been charged @x1 in rental debt for @x2.", CMLib.beanCounter().nameCurrencyShort(merchantM, charge), rec.itemName));
						}
					}
					if(now >= rec.mudReclaimDateMs)
					{
						finished.add(rec);
						if(renterM != null)
							renterM.tell(L("You have paid the maximum rental cost for @x1 and now own it.", rec.itemName));
					}
				}
			}
		}
		for(final CheckedOutRecord rec : finished)
			records.remove(rec);
		return true;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final Room R = mob.location();
		if(R == null)
			return false;
		makeActive(mob);
		boolean listOnly = false;
		boolean remove = false;
		boolean add = false;
		double val = -1.0;
		String itemName = "";
		Environmental target = null;
		final List<String> cmds = new ArrayList<String>(commands);
		if(cmds.size() == 0)
			listOnly = true;
		else
		if(cmds.get(0).equalsIgnoreCase("list"))
		{
			if(cmds.size() == 1)
				listOnly = true;
			else
			{
				add = true;
				cmds.remove(0);
			}
		}
		else
		if(cmds.get(0).equalsIgnoreCase("remove")||cmds.get(0).equalsIgnoreCase("delete"))
		{
			remove = true;
			cmds.remove(0);
		}
		else
			add = true;
		if(remove)
		{
			if(cmds.size() == 0)
			{
				commonTelL(mob, "Remove what item from the rental list?");
				return false;
			}
			itemName = CMParms.combine(cmds, 0);
			for(final CheckedOutRecord rec : records)
			{
				if(rec.itemName.equalsIgnoreCase(itemName))
				{
					commonFaiL(mob, commands, "'@x1' is currently rented out.", itemName);
					return false;
				}
			}
			target = getShop().getStock(itemName, mob);
			if(target == null)
			{
				commonFaiL(mob, commands, "'@x1' is not on your rental list.", itemName);
				return false;
			}
		}
		else
		if(add)
		{
			if(cmds.size() > 1)
			{
				final String s = cmds.get(cmds.size() - 1);
				if(CMath.isInteger(s))
				{
					final int i = CMath.s_int(s);
					if(i > 0)
					{
						val = i;
						cmds.remove(cmds.size() - 1);
					}
				}
				else
				{
					final long numberCoins = CMLib.english().parseNumPossibleGold(mob, s);
					if(numberCoins > 0)
					{
						final String currency = CMLib.english().parseNumPossibleGoldCurrency(mob, s);
						final double denom = CMLib.english().parseNumPossibleGoldDenomination(mob, currency, s);
						if(denom > 0.0)
						{
							val = CMath.mul(numberCoins, denom);
							cmds.remove(cmds.size() - 1);
						}
					}
				}
			}
			itemName = CMParms.combine(cmds, 0);
			target = mob.fetchItem(null, Wearable.FILTER_UNWORNONLY, itemName);
			if(target == null)
			{
				commonFaiL(mob, commands, "You don't seem to be carrying '@x1'.", itemName);
				return false;
			}
			if(((target instanceof Container)&&(((Container)target).getContents().size() > 0))
			||(target instanceof PrivateProperty)
			||(target instanceof Boardable)
			||(target instanceof LandTitle)
			||(!canSell(mob, target)))
			{
				commonFaiL(mob, commands, target, null, "You may not rent <T-NAME>.");
				return false;
			}
			if(target instanceof Item)
			{
				final double maxRate = Math.min(((Item)target).value() * 10.0, CMath.div((double)((Item)target).value(), 100.0) * adjustedLevel(mob, asLevel));
				final Double oldRate = rentalRates.get(((Item)target).Name());
				if((val <= 0.0)&&(oldRate != null))
					val = oldRate.doubleValue();
				if((val <= 0.0)&&(getShop().numberInStock(mob, target) <= 0))
				{
					commonFaiL(mob, commands, "You failed to specify a daily rental price for '@x1'.", itemName);
					return false;
				}
				if((val > 0.0)&&(val > maxRate))
				{
					commonFaiL(mob, commands, "You may not charge more than @x1 per day to rent that.", CMLib.beanCounter().nameCurrencyShort(mob, maxRate));
					return false;
				}
			}
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		if(success)
		{
			if(listOnly)
			{
				final StringBuilder str = new StringBuilder("");
				final Iterator<Environmental> i = getShop().getStoreInventory();
				while(i.hasNext())
				{
					final Environmental E = i.next();
					if(E instanceof Item)
					{
						final Item I = (Item)E;
						if((doISellThis(I))
						&&((!(I instanceof ClanItem))||(mob.getClanRole(((ClanItem)I).clanID()) != null)))
						{
							final Double rate = rentalRates.get(I.Name());
							if((rate != null)&&(rate.doubleValue() > 0.0))
								str.append(L("@x1 rents for @x2 per day.\n\r", I.name(), CMLib.beanCounter().nameCurrencyShort(mob, rate.doubleValue())));
						}
					}
				}
				for(final CheckedOutRecord rec : records)
				{
					if(rec.itemName.length() > 0)
						str.append(L("@x1 is currently rented to @x2.\n\r", rec.itemName, rec.playerName));
				}
				if(str.length() == 0)
					str.append(L("Nothing is for rent right now."));
				mob.tell(str.toString());
				return true;
			}
			if(remove)
			{
				final String removedName = target.Name();
				Environmental E = getShop().removeStock(itemName, mob);
				while(E != null)
				{
					if(E instanceof Item)
						mob.addItem((Item)E);
					E = getShop().removeStock(itemName, mob);
				}
				rentalRates.remove(removedName);
				commonTelL(mob, "@x1 has been removed from your rental list.", removedName);
				mob.recoverCharStats();
				mob.recoverPhyStats();
				mob.recoverMaxState();
				return true;
			}
			final String stockName = target.Name();
			final CMMsg msg = CMClass.getMsg(mob, target, CMMsg.MSG_SELL, L("<S-NAME> list(s) <T-NAME> for rent at @x1 per day.", CMLib.beanCounter().nameCurrencyShort(mob, val)));
			if(mob.location().okMessage(mob, msg))
			{
				mob.location().send(mob, msg);
				getShop().addStoreInventory(target, 1, (int)Math.round(val));
				rentalRates.put(stockName, Double.valueOf(val));
				if(target instanceof Item)
					mob.delItem((Item)target);
			}
			mob.location().recoverRoomStats();
			mob.recoverPhyStats();
			return true;
		}
		else
			return beneficialVisualFizzle(mob, null, L("<S-NAME> fail(s) to tend to <S-HIS-HER> rental stock."));
	}
}
