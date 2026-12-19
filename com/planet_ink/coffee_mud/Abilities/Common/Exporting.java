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

public class Exporting extends CommonSkill
{
	@Override
	public String ID()
	{
		return "Exporting";
	}

	private final static String	localizedName	= CMLib.lang().L("Exporting");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "EXPORT", "EXPORTING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	protected transient final List<String[]> pending = new Vector<String[]>();

	public Exporting()
	{
		super();
		verb = "";
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL|Ability.DOMAIN_ECONOMIC;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	@Override
	public int usageType()
	{
		return Ability.USAGE_MOVEMENT;
	}

	@Override
	protected int overrideMana()
	{
		return Ability.COST_ALL;
	}

	@Override
	protected int canAffectCode()
	{
		return Ability.CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return Ability.CAN_ITEMS;
	}

	@Override
	public String displayText()
	{
		return "";
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(pending.size() == 0)
			return false;
		final long now = System.currentTimeMillis();
		final Iterator<String[]> it = pending.iterator();
		while(it.hasNext())
		{
			final String[] S = it.next();
			final long deliverAt = CMath.s_long(S[5]);
			final long payAt = CMath.s_long(S[6]);
			final double priceD = CMath.s_double(S[4]);
			if((now >= deliverAt)
			&&(S[7].equals("0")))
			{
				S[7] = "1";
				if(affected instanceof MOB)
					((MOB)affected).tell(L("A wagon has delivered @x1 to @x2. A courier is on the way back with your payment.", S[0], S[1]));
			}
			if(now >= payAt)
			{
				if(affected instanceof MOB)
				{
					final MOB mob = (MOB)affected;
					final Room contactR = CMLib.map().getRoom(S[2]);
					final MOB contactM = (contactR == null)?null:contactR.fetchInhabitant(S[1]);
					if(contactM != null)
						CMLib.beanCounter().subtractMoney(contactM, S[3], priceD);
					CMLib.beanCounter().addMoney(mob, S[3], priceD);
					mob.tell(L("A courier from @x1 pays you @x2 for @x3.", S[1], CMLib.beanCounter().nameCurrencyShort(mob, priceD), S[0]));
				}
				it.remove();
			}
		}
		return pending.size() > 0;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		if((mob == null)||(mob.location() == null))
			return false;
		if(commands.size() == 0)
		{
			mob.tell(L("Export what?"));
			return false;
		}
		final String itemName = CMParms.combine(commands, 0);
		final Item toolI = mob.fetchItem(null, Wearable.FILTER_UNWORNONLY, itemName);
		if(toolI == null)
		{
			mob.tell(L("You don't have '@x1' to export.", itemName));
			return false;
		}
		final Ability ownedA = mob.fetchAbility("MakeTradeContacts");
		if(!(ownedA instanceof MakeTradeContacts))
		{
			mob.tell(L("You don't keep any trade contacts."));
			return false;
		}
		final MakeTradeContacts bookA = (MakeTradeContacts)ownedA;
		int bestAreas = Integer.MAX_VALUE;
		MOB bestContactM = null;
		String bestContactRoomID = "";
		String bestCurrency = "";
		double bestPriceD = 0.0;
		final double reductionPct = 25.0 - (2.0 * getXLEVELLevel(mob));
		for(final String[] contact : bookA.contacts)
		{
			final Room contactR = CMLib.map().getRoom(contact[3]);
			final MOB contactM = (contactR == null)?null:contactR.fetchInhabitant(contact[0]);
			if((contactR != null)&&(contactM != null))
			{
				final ShopKeeper contactSK = CMLib.coffeeShops().getShopKeeper(contactM);
				if((contactSK != null)
				&&(contactSK.getShop(contactM) != null)
				&&(CMLib.coffeeShops().doISellThis(toolI, contactSK)))
				{
					final Area fromA = mob.location().getArea();
					final Area toA = contactR.getArea();
					int areas = -1;
					if((fromA != null)&&(toA != null))
					{
						if(fromA.Name().equalsIgnoreCase(toA.Name()))
							areas = 1;
						else
						{
							final Map<String,Integer> seen = new HashMap<String,Integer>();
							final LinkedList<Area> queue = new LinkedList<Area>();
							seen.put(fromA.Name().toUpperCase(), Integer.valueOf(1));
							queue.add(fromA);
							while((areas < 0)&&(!queue.isEmpty()))
							{
								final Area A = queue.removeFirst();
								final int dist = seen.get(A.Name().toUpperCase()).intValue();
								final Enumeration<Room> r = A.getCompleteMap();
								if(r != null)
								{
									while((areas < 0)&&(r.hasMoreElements()))
									{
										final Room R = r.nextElement();
										if(R != null)
										{
											final Room[] doors = R.rawDoors();
											if(doors != null)
											{
												for(int d = 0;(d < doors.length)&&(areas < 0);d++)
												{
													if((doors[d] != null)&&(doors[d].getArea() != null))
													{
														final Area A2 = doors[d].getArea();
														final String name = A2.Name().toUpperCase();
														if(!seen.containsKey(name))
														{
															if(name.equals(toA.Name().toUpperCase()))
																areas = dist + 1;
															else
															{
																seen.put(name, Integer.valueOf(dist + 1));
																queue.add(A2);
															}
														}
													}
												}
											}
										}
									}
								}
							}
						}
					}
					if(areas >= 1)
					{
						final double pctLeft = 1.0 - ((areas * reductionPct) / 100.0);
						if(pctLeft > 0.0)
						{
							final Cost cost = CMLib.coffeeShops().pawningPrice(contactM, mob, toolI, contactSK);
							if((cost != null)&&(cost.type() == CostDef.CostType.GOLD))
							{
								final String currency = (cost.currency() == null)?"":cost.currency();
								final double saleD = cost.priceD() * pctLeft;
								if((saleD > 0.0)
								&&(CMLib.beanCounter().getTotalAbsoluteValue(contactM, currency) >= saleD)
								&&(areas < bestAreas))
								{
									bestAreas = areas;
									bestContactM = contactM;
									bestContactRoomID = contact[3];
									bestCurrency = currency;
									bestPriceD = saleD;
								}
							}
						}
					}
				}
			}
		}
		if(bestContactM == null)
		{
			mob.tell(L("You have no trade contacts able to buy @x1.", toolI.name()));
			return false;
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;
		final boolean success = proficiencyCheck(mob, 0, auto);
		if(success)
		{
			final CMMsg msg = CMClass.getMsg(mob, toolI, this, CMMsg.MSG_HANDS, L("<S-NAME> arrange(s) for @x1 to be hauled to @x2.", toolI.name(), bestContactM.Name()));
			if(mob.location().okMessage(mob, msg))
			{
				mob.location().send(mob, msg);
				final long now = System.currentTimeMillis();
				final long hours = CMProps.getMillisPerMudHour();
				pending.add(new String[] { 
						toolI.name(), bestContactM.Name(), bestContactRoomID, bestCurrency, 
						Double.toString(bestPriceD), Long.toString(now + (bestAreas * hours)), 
						Long.toString(now + (bestAreas * 3L * hours)), "0" });
				mob.delItem(toolI);
				if(mob.fetchEffect(ID()) == null)
				{
					final Exporting E = (Exporting)copyOf();
					E.setInvoker(mob);
					E.startTickDown(mob, mob, Integer.MAX_VALUE);
				}
			}
		}
		else
			return beneficialVisualFizzle(mob, toolI, L("<S-NAME> fail(s) to arrange transport for @x1.", toolI.name()));
		return success;
	}
}
