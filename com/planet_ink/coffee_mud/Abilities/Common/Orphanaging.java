package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.interfaces.CostDef.CostType;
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
public class Orphanaging extends Merchant
{
	@Override
	public String ID()
	{
		return "Orphanaging";
	}

	public Orphanaging()
	{
		super();
		super.whatIsSoldMask = ShopKeeper.DEAL_GENERAL;
		addSoldType(ShopKeeper.DEAL_CHILDREN);
	}

	private final static String	localizedName	= CMLib.lang().L("Orphanaging");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[]	triggerStrings	= I(new String[] { "ORPHANAGE", "ORPHANAGING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	protected double	buyPriceD	= 0.0;

	protected boolean	buyOnly		= false;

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
	public String text()
	{
		return "PRICE="+buyPriceD+" BUYONLY="+buyOnly;
	}

	@Override
	public String miscTextFormat()
	{
		return "(((PRICE=[NUMBER(prompt=Maximum price/colh=Price)])"
			+"/(BUYONLY=[CHECK(name=BUYONLY/prompt=Buy only/colh=Buy only)]))...)";
	}

	@Override
	public void setMiscText(final String newMiscText)
	{
		buyPriceD = CMath.s_double(CMParms.getParmStr(newMiscText, "PRICE", "0"));
		buyOnly = CMath.s_bool(CMParms.getParmStr(newMiscText, "BUYONLY", "false"));
	}

	protected boolean isOrphanable(final Environmental E)
	{
		if((E instanceof MOB)&&(((MOB)E).isPlayer()))
			return false;
		if(!CMLib.flags().isAgedChild(E))
			return false;
		if(E instanceof CagedAnimal)
		{
			final MOB babeM=((CagedAnimal)E).unCageMe();
			final boolean intelI=(babeM != null)&&(!CMLib.flags().isAnimalIntelligence(babeM));
			if(babeM != null)
				babeM.destroy();
			return intelI;
		}
		return (E instanceof MOB)&&(!CMLib.flags().isAnimalIntelligence((MOB)E));
	}

	@Override
	protected boolean canSell(final MOB mob, final Environmental E)
	{
		if(!isOrphanable(E))
		{
			commonTelL(mob,"@x1 is not an orphan.",E.name());
			return false;
		}
		return true;
	}

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM=deriveMerchant(msg.source());
		if((merchantM != null)
		&&(msg.targetMinor() == CMMsg.TYP_SELL)
		&&((msg.amITarget(merchantM)) || (msg.amITarget(affected)))
		&&(isOrphanable(msg.tool()))
		&&(isActive(merchantM)))
		{
			final MOB parentM=msg.source();
			final Physical childP=(Physical)msg.tool();
			final List<String> parentsV=CMLib.flags().getParents(childP);
			if((parentsV.size() > 0)&&(!CMParms.containsIgnoreCase(parentsV,parentM.Name())))
			{
				parentM.tell(L("Only a parent of @x1 may sell @x2.",childP.name(),(childP instanceof MOB)?((MOB)childP).charStats().himher():L("it")));
				return false;
			}
			final Ability A=merchantM.fetchAbility(ID());
			final double limitD=((A instanceof Orphanaging)&&(((Orphanaging)A).buyPriceD > 0.0)) ? ((Orphanaging)A).buyPriceD : buyPriceD;
			final double offerD=orphanPrice(merchantM,parentM,childP);
			if((limitD > 0.0)&&(offerD > limitD))
			{
				merchantM.tell(L("You aren't willing to pay @x1 for @x2.",CMLib.beanCounter().nameCurrencyShort(merchantM,offerD),childP.name()));
				parentM.tell(L("@x1 won't pay more than @x2 for @x3.",merchantM.name(),CMLib.beanCounter().nameCurrencyShort(merchantM,limitD),childP.name()));
				return false;
			}
			if(offerD > CMLib.beanCounter().getTotalAbsoluteValue(merchantM,CMLib.beanCounter().getCurrency(merchantM)))
			{
				merchantM.tell(L("You can't afford to buy @x1 right now.",childP.name()));
				parentM.tell(L("@x1 can't afford to buy @x2 right now.",merchantM.name(),childP.name()));
				return false;
			}
			return true;
		}
		return super.okMessage(myHost,msg);
	}

	private double orphanPrice(final MOB merchantM, final MOB parentM, final Physical childP)
	{
		final Cost offer=CMLib.coffeeShops().pawningPrice(merchantM,parentM,childP,this);
		double offerD=((offer != null)&&(offer.type() == CostType.GOLD))?offer.priceD():0.0;
		if((offerD > 0.0)&&(!merchantM.isMonster()))
		{
			final double chaD=Math.max(1.0,merchantM.charStats().getStat(CharStats.STAT_CHARISMA));
			final double wisD=Math.max(3.0,parentM.charStats().getStat(CharStats.STAT_WISDOM));
			offerD=(offerD*2.0)-(offerD*((chaD-wisD)/((chaD+wisD)*0.8)));
		}
		return offerD;
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		final MOB merchantM=deriveMerchant(msg.source());
		final Ability A=(merchantM==null)?null:merchantM.fetchAbility(ID());
		if((merchantM != null)
		&&(msg.targetMinor() == CMMsg.TYP_SELL)
		&&((msg.amITarget(merchantM)) || (msg.amITarget(affected)))
		&&(isOrphanable(msg.tool()))
		&&(isActive(merchantM)))
		{
			final boolean keepI=buyOnly||((A instanceof Orphanaging)&&(((Orphanaging)A).buyOnly));
			final MOB parentM=msg.source();
			final Physical childP=(Physical)msg.tool();
			final double payD=orphanPrice(merchantM,parentM,childP);
			final String currency=CMLib.beanCounter().getCurrency(merchantM);
			CMLib.beanCounter().subtractMoney(merchantM,currency,payD);
			CMLib.beanCounter().giveSomeoneMoney(merchantM,parentM,currency,payD);
			parentM.tell(L("@x1 pays you @x2 for @x3.",merchantM.name(),CMLib.beanCounter().nameCurrencyShort(merchantM,payD),childP.name()));
			final int profI=(A != null)?A.proficiency():100;
			if((!keepI)&&(CMLib.dice().rollPercentage() <= profI))
			{
				if(childP instanceof MOB)
				{
					final MOB newM=(MOB)childP.copyOf();
					newM.setStartRoom(null);
					newM.setLiegeID("");
					newM.setClan("", Integer.MIN_VALUE);
					getShop().addStoreInventory(newM);
					((MOB)childP).setFollowing(null);
					((MOB)childP).destroy();
				}
				else
				{
					((Item)childP).unWear();
					((Item)childP).removeFromOwnerContainer();
					getShop().addStoreInventory((Item)childP,1,-1);
				}
			}
			else
			{
				if(!keepI)
					merchantM.tell(L("You fail to put @x1 up for sale.",childP.name()));
				if(childP instanceof MOB)
					CMLib.commands().postFollow((MOB)childP,merchantM,true);
				else
					merchantM.addItem((Item)childP);
			}
		}
		else
			super.executeMsg(myHost,msg);
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		makeActive(mob);
		if(commands.size() == 0)
		{
			commonTelL(mob,"Orphanage what? Enter \"orphanage list\", \"orphanage remove <child>\", \"orphanage <child> <price>\", \"orphanage buy <price>\", or \"orphanage buyonly <price>\".");
			return false;
		}
		final String first = commands.get(0);
		if(first.equalsIgnoreCase("buy") || first.equalsIgnoreCase("buyonly"))
		{
			double priceD = buyPriceD;
			if(commands.size() > 1)
			{
				final String s = CMParms.combine(commands, 1);
				priceD = CMath.s_double(s);
				if(priceD <= 0.0)
				{
					final long numberCoins = CMLib.english().parseNumPossibleGold(mob, s);
					if(numberCoins > 0)
						priceD = CMath.mul(numberCoins, CMLib.english().parseNumPossibleGoldDenomination(mob, CMLib.english().parseNumPossibleGoldCurrency(mob, s), s));
				}
				if(priceD <= 0.0)
				{
					commonTelL(mob,"'@x1' is not a price.",s);
					return false;
				}
			}
			if(priceD <= 0.0)
			{
				commonTelL(mob,"You aren't buying children right now.  Enter \"orphanage buy <price>\" to change that.");
				return false;
			}
			final int[] consumed = usageCost(mob, false);
			if(!testUsageCost(mob, false, consumed, auto, commands))
				return false;
			mob.curState().adjMovement(-consumed[1], mob.maxState());
			buyPriceD = priceD;
			buyOnly = first.equalsIgnoreCase("buyonly");
			final Ability A = mob.fetchAbility(ID());
			if((A instanceof Orphanaging) && (A != this))
			{
				((Orphanaging)A).buyPriceD = buyPriceD;
				((Orphanaging)A).buyOnly = buyOnly;
			}
			if(buyOnly)
				commonTelL(mob,"You will now pay up to @x1 for children brought to you, and keep them off the market.",CMLib.beanCounter().nameCurrencyShort(mob,buyPriceD));
			else
				commonTelL(mob,"You will now pay up to @x1 for children brought to you, and offer them for sale.",CMLib.beanCounter().nameCurrencyShort(mob,buyPriceD));
			return true;
		}
		if((first.equalsIgnoreCase("list"))&&(commands.size() > 1))
			commands.remove(0);
		return super.invoke(mob, commands, givenTarget, auto, asLevel);
	}
}
