package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.interfaces.CostDef.CostType;
import com.planet_ink.coffee_mud.Libraries.interfaces.ShoppingLibrary.BuySellFlag;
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
 * Sells a whole lot of goods to a shopkeeper at once, be it a package of identical
 * items, a bundle, or a load of raw goods.  Such lots are normally bought at a
 * price cut down by how much of that stock the shopkeeper already has, or refused
 * outright, so this is what lets the whole lot move.  The shopkeeper pays no more
 * than half of what the lot is worth, and stocks the goods unpackaged, so a
 * package of twelve knives becomes one knife with twelve available.
 * Payment is no more than half of what each item would fetch if sold
 * on its own, times the number of items in the lot.
 */
public class Wholesaling extends CommonSkill
{
	@Override
	public String ID()
	{
		return "Wholesaling";
	}

	private final static String localizedName = CMLib.lang().L("Wholesaling");

	@Override
	public String name()
	{
		return localizedName;
	}

	private static final String[] triggerStrings = I(new String[] { "WHOLESALE", "WHOLESALING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_INFLUENTIAL;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_INDIFFERENT;
	}

	@Override
	public void initializeClass()
	{
		if(!uninvokeEmptiesV.contains(ID()))
			uninvokeEmptiesV.add(ID());
	}

	@Override
	protected int canAffectCode()
	{
		return Ability.CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int usageType()
	{
		return USAGE_MANA;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		if(commands.size() < 1)
		{
			mob.tell(L("Wholesale what? Enter \"WHOLESALE [LOT NAME]\" to sell a lot of goods to a shopkeeper."));
			return false;
		}
		commands.add(0, "SELL");
		final Environmental shopkeeper = CMLib.english().parseShopkeeper(mob, commands, "to", L("Wholesale what to whom?"));
		if(shopkeeper == null)
			return false;
		if(commands.size() == 0)
		{
			mob.tell(L("Wholesale what? Enter \"WHOLESALE [LOT NAME]\" to sell a lot of goods to a shopkeeper."));
			return false;
		}
		final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(shopkeeper);
		if(SK == null)
		{
			mob.tell(L("@x1 is not interested in buying anything.", shopkeeper.name()));
			return false;
		}
		final String itemName = CMParms.combine(commands, 0);
		final Item lotI = mob.findItem(null, itemName);
		if(lotI == null)
		{
			mob.tell(L("You don't seem to have '@x1'.", itemName));
			return false;
		}
		if((!(lotI instanceof PackagedItems))&&(!(lotI instanceof AutoBundler)))
		{
			mob.tell(L("@x1 is not a package or a bundle of goods.", lotI.name()));
			return false;
		}
		final Item wareI;
		final int count;
		if(lotI instanceof PackagedItems)
		{
			if(!((PackagedItems)lotI).areAllItemsTheSame())
			{
				mob.tell(L("All the items in @x1 have to be the same kind of thing.", lotI.name()));
				return false;
			}
			wareI = ((PackagedItems)lotI).peekFirstItem();
			count = ((PackagedItems)lotI).numberOfItemsInPackage();
		}
		else
		{
			wareI = lotI;
			count = ((AutoBundler)lotI).getBundleSize();
		}
		if(wareI == null)
		{
			mob.tell(L("There is nothing in @x1.", lotI.name()));
			return false;
		}
		if(count <= 1)
		{
			mob.tell(L("There is only one of @x1 in @x2.  Wholesaling is for whole lots.", wareI.name(), lotI.name()));
			return false;
		}
		final MOB shopM = (shopkeeper instanceof MOB) ? (MOB)shopkeeper : mob;
		final double budgetD = CMLib.beanCounter().getTotalAbsoluteValue(shopM, CMLib.beanCounter().getCurrency(shopM));
		final Environmental evalI;
		if((lotI instanceof AutoBundler)
		&&(!(lotI instanceof PackagedItems))
		&&(!(lotI instanceof RawMaterial)))
			evalI = (Item)lotI.copyOf();
		else
			evalI = lotI;
		if(!CMLib.coffeeShops().pawnEvaluation(shopM, mob, evalI, SK, budgetD, budgetD * 100, BuySellFlag.RETAIL))
			return false;

		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;

		final boolean success = proficiencyCheck(mob, (2 * getXLEVELLevel(mob)), auto);

		final CMMsg msg = CMClass.getMsg(mob, shopkeeper, lotI, CMMsg.MSG_SPEAK, L("<S-NAME> wholesale(s) <O-NAME> to <T-NAMESELF>."));
		if(success)
		{
			if(mob.location().okMessage(mob, msg))
			{
				mob.location().send(mob, msg);
				final Environmental lotPricingI;
				if((lotI instanceof AutoBundler)
				&&(!(lotI instanceof PackagedItems))
				&&(!(lotI instanceof RawMaterial)))
					lotPricingI = (Item)lotI.copyOf();
				else
					lotPricingI = lotI;
				final Cost lotCost = CMLib.coffeeShops().pawningPrice(shopM, mob, lotPricingI, SK);
				final double lotOfferD = ((lotCost != null)&&(lotCost.type() == CostType.GOLD)) ? lotCost.priceD() : 0.0;
				final Item unitPricingI;
				if(lotI instanceof PackagedItems)
					unitPricingI = wareI;
				else
				{
					unitPricingI = (Item)wareI.copyOf();
					if(unitPricingI instanceof RawMaterial)
					{
						unitPricingI.basePhyStats().setWeight(1);
						unitPricingI.phyStats().setWeight(1);
						final int bv = unitPricingI.baseGoldValue();
						if(bv > count)
							unitPricingI.setBaseValue((int)Math.round(bv / (double)count));
						else
						if(bv > 0)
							unitPricingI.setBaseValue(1);
					}
					else
					if(unitPricingI instanceof AutoBundler)
						((AutoBundler)unitPricingI).setBundleSize(1);
				}
				final Cost unitCost = CMLib.coffeeShops().pawningPrice(shopM, mob, unitPricingI, SK);
				final double unitOfferD = ((unitCost != null)&&(unitCost.type() == CostType.GOLD)) ? unitCost.priceD() : 0.0;
				final double payD = Math.min(lotOfferD, CMath.mul(unitOfferD, count / 2.0));
				final String currency = CMLib.beanCounter().getCurrency(shopM);
				if(!(shopM instanceof ShopKeeper))
					CMLib.beanCounter().subtractMoney(shopM, currency, payD);
				CMLib.beanCounter().giveSomeoneMoney(shopM, mob, currency, payD);
				mob.recoverPhyStats();
				mob.tell(L("@x1 pays you @x2 for @x3.", shopM.name(), CMLib.beanCounter().nameCurrencyShort(shopM, payD), lotI.name()));
				final Item stockI = (lotI instanceof PackagedItems) ? wareI : lotI;
				final int stockN = (lotI instanceof PackagedItems) ? count : 1;
				lotI.unWear();
				lotI.removeFromOwnerContainer();
				if(stockI instanceof Physical)
				{
					final Ability privateEffect = ((Physical)stockI).fetchEffect("Prop_PrivateProperty");
					if(privateEffect != null)
						((Physical)stockI).delEffect(privateEffect);
				}
				SK.getShop(mob).addStoreInventory(stockI, stockN, -1);
			}
		}
		else
			return beneficialVisualFizzle(mob, null, L("<S-NAME> can't seem to strike a wholesale deal."));
		return success;
	}
}
