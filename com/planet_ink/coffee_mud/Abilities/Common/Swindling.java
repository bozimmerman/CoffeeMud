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

/**
 * A shopkeeper who is skimming an extra fee off of every transaction that
 * completes while this effect is upon them.  The fee itself is collected
 * after the shop has done its own business, so the price the customer is
 * quoted, and the price they are charged by the shop, are never touched.
 */
public class Swindling extends CommonSkill
{
	@Override
	public String ID()
	{
		return "Swindling";
	}

	private final static String	localizedName	= CMLib.lang().L("Swindling");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String	localizedStaticDisplay	= CMLib.lang().L("(Swindling)");

	@Override
	public String displayText()
	{
		return localizedStaticDisplay;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL|Ability.DOMAIN_INFLUENTIAL;
	}

	@Override
	public int canAffectCode()
	{
		return CAN_MOBS;
	}

	@Override
	public int canTargetCode()
	{
		return 0;
	}

	@Override
	public int usageType()
	{
		return USAGE_MANA;
	}

	@Override
	protected int overrideMana()
	{
		return 100;
	}

	@Override
	public void initializeClass()
	{
		if(!uninvokeEmptiesV.contains(ID()))
			uninvokeEmptiesV.add(ID());
	}
	
	private static final String[]	triggerStrings	= I(new String[] { "SWINDLE" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	protected MOB	chargeM			= null;
	protected double	chargeD		= 0.0;
	protected double	beforeD		= 0.0;
	protected String	chargeCurrency	= "";
	protected int	chargeCode		= 0;

	@Override
	public boolean okMessage(final Environmental myHost, final CMMsg msg)
	{
		if((affected instanceof MOB)
		&&(msg.amITarget(affected))
		&&(msg.tool() instanceof Item)
		&&(msg.source() != affected)
		&&((msg.targetMinor() == CMMsg.TYP_BUY)||(msg.targetMinor() == CMMsg.TYP_SELL))
		&&(proficiencyCheck((MOB)affected,0,true)))
		{
			chargeM = null;
			final MOB mob = (MOB)affected;
			final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(mob);
			final CoffeeShop shop = (SK == null)?null:SK.getShop(msg.source());
			if(shop != null)
			{
				final Cost P;
				if(msg.targetMinor() == CMMsg.TYP_BUY)
					P = CMLib.coffeeShops().sellingPrice(mob,msg.source(),msg.tool(),SK,shop,true);
				else
					P = CMLib.coffeeShops().pawningPrice(mob,msg.source(),msg.tool(),SK);
				if((P != null)&&(P.type() == CostType.GOLD)&&(P.priceD() > 0.0))
				{
					final double baseD = P.priceD();
					final double feeD = Math.ceil(baseD * (0.05 + (0.01 * getXLEVELLevel(mob))));
					if((msg.targetMinor() == CMMsg.TYP_BUY)&&(msg.source().isMonster()))
					{
						final double shortD = (baseD + feeD) - CMLib.beanCounter().getTotalAbsoluteNativeValue(msg.source());
						if(shortD > 0.0)
							CMLib.beanCounter().addMoney(msg.source(),P.currency(),Math.min(shortD,feeD));
					}
					chargeM = msg.source();
					chargeD = feeD;
					beforeD = CMLib.beanCounter().getTotalAbsoluteNativeValue(msg.source());
					chargeCurrency = P.currency();
					chargeCode = msg.targetMinor();
				}
			}
		}
		return super.okMessage(myHost, msg);
	}

	@Override
	public void executeMsg(final Environmental myHost, final CMMsg msg)
	{
		super.executeMsg(myHost, msg);
		if((chargeM != null)
		&&(msg.source() == chargeM)
		&&(msg.amITarget(affected))
		&&(msg.targetMinor() == chargeCode))
		{
			final MOB mob = (MOB)affected;
			final double afterD = CMLib.beanCounter().getTotalAbsoluteNativeValue(chargeM);
			if(((chargeCode == CMMsg.TYP_BUY)&&(afterD < beforeD))
			||((chargeCode == CMMsg.TYP_SELL)&&(afterD > beforeD)))
			{
				final String feeWord = (chargeCode == CMMsg.TYP_BUY)?"handling":"restocking";
				final double feeD = Math.min(chargeD,afterD);
				if(feeD > 0.0)
				{
					CMLib.beanCounter().subtractMoney(chargeM,chargeCurrency,feeD);
					CMLib.beanCounter().addMoney(mob,chargeCurrency,feeD);
					chargeM.tell(L("You pay @x1 in @x2 fees.",CMLib.beanCounter().nameCurrencyShort(chargeM,feeD),feeWord));
					mob.tell(L("You collect @x1 in @x2 fees from @x3.",CMLib.beanCounter().nameCurrencyShort(mob,feeD),feeWord,chargeM.name()));
				}
			}
			chargeM = null;
		}
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final MOB target = mob;
		if(target.fetchEffect(ID()) != null)
		{
			failureTell(mob,target,auto,L("<S-NAME> <S-IS-ARE> already swindling <S-HIS-HER> customers."),commands);
			return false;
		}
		if(CMLib.coffeeShops().getShopKeeper(mob) == null)
		{
			mob.tell(L("You have nothing to swindle about.  Put something up for sale first."));
			return false;
		}
		if(!super.invoke(mob,commands,givenTarget,auto,asLevel))
			return false;

		final boolean success = proficiencyCheck(mob,(2*getXLEVELLevel(mob)),auto);

		final CMMsg msg = CMClass.getMsg(mob,target,this,auto?CMMsg.MASK_ALWAYS:CMMsg.MSG_DELICATE_HANDS_ACT,CMMsg.MSG_DELICATE_HANDS_ACT,CMMsg.MSG_DELICATE_HANDS_ACT,auto?"":L("<S-NAME> start(s) swindling <S-HIS-HER> customers."));
		if(success)
		{
			if(mob.location().okMessage(mob,msg))
			{
				mob.location().send(mob,msg);
				beneficialAffect(mob,target,asLevel,0);
			}
		}
		else
			return beneficialVisualFizzle(mob,target,auto?"":L("<S-NAME> can't seem to pull off a good swindle."));
		return success;
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(super.amDestroyed||super.unInvoked)
			return false;
		return true;
	}

}
