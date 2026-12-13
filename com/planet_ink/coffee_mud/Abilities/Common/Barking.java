package com.planet_ink.coffee_mud.Abilities.Common;
import com.planet_ink.coffee_mud.core.interfaces.*;
import com.planet_ink.coffee_mud.core.*;
import com.planet_ink.coffee_mud.core.collections.*;
import com.planet_ink.coffee_mud.Abilities.Skills.StdSkill;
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
public class Barking extends StdSkill
{
	@Override
	public String ID()
	{
		return "Barking";
	}

	private final static String localizedName = CMLib.lang().L("Barking");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String localizedStaticDisplay = CMLib.lang().L("(Barking)");

	@Override
	public String displayText()
	{
		return localizedStaticDisplay;
	}

	@Override
	protected int canAffectCode()
	{
		return CAN_MOBS;
	}

	@Override
	protected int canTargetCode()
	{
		return 0;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_BENEFICIAL_SELF;
	}

	private static final String[] triggerStrings = I(new String[] { "BARK", "BARKING" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	@Override
	public int usageType()
	{
		return USAGE_MANA;
	}

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_INFLUENTIAL;
	}

	private final static String[] barkTemplates = new String[]
	{
		"@x1! Get your @x1 here!",
		"@x1, @x1. Just @x2 for @x1!",
		"Best @x1 in town. Come get one today!",
		"@x2 for the greatest @x1 around!",
		"Now selling @x3!",
		"Cheap @x1!  @x2!",
		"Best price on @x3.",
		"Greatest @x4 @x3 sold here!"
	};

	protected final ExpireVector<MOB> barked = new ExpireVector<MOB>(CMProps.getMillisPerMudHour());
	protected int tickTock = 0;

	@Override
	public void executeMsg(final Environmental host, final CMMsg msg)
	{
		super.executeMsg(host,msg);
		if(affected instanceof MOB)
		{
			final MOB mob = (MOB)affected;
			if((msg.source() == mob)
			&&(msg.target() == mob.location())
			&&(msg.targetMinor() == CMMsg.TYP_LEAVE))
				unInvoke();
		}
	}

	protected void enticeCustomers(final MOB mob, final Item wareI, final double price)
	{
		final List<MOB> choicesV = new ArrayList<MOB>();
		final int bonus = super.getXLEVELLevel(mob);
		for(int i=0;i<mob.location().numInhabitants();i++)
		{
			final MOB customerM = mob.location().fetchInhabitant(i);
			if((customerM != null)
			&&(customerM != mob)
			&&(!barked.contains(customerM))
			&&(!CMLib.flags().isAnimalIntelligence(customerM))
			&&(CMLib.flags().canBeSeenBy(customerM,mob))
			&&(CMLib.flags().canBeSeenBy(mob,customerM))
			&&(CMLib.flags().canBeHeardSpeakingBy(mob,customerM))
			&&(CMLib.flags().isAliveAwakeMobileUnbound(customerM,true))
			&&(!customerM.isInCombat())
			&&(mob.mayIFight(customerM))
			&&(!mob.getGroupMembers(new HashSet<MOB>()).contains(customerM))
			&&((price <= 0.0)
				||(CMLib.beanCounter().getTotalAbsoluteNativeValue(customerM) >= price))
			&&(CMLib.dice().rollPercentage() + bonus > (customerM.charStats().getSave(CharStats.STAT_SAVE_JUSTICE)+(CMLib.flags().isGood(mob)?10:0))))
				choicesV.add(customerM);
		}
		if((choicesV.size()>0)
		&&(super.proficiencyCheck(mob, 0, false)))
		{
			final MOB M = choicesV.get(CMLib.dice().roll(1, choicesV.size(), -1));
			barked.add(M);
			M.doCommand(CMParms.parse("BUY \""+wareI.name()+"\" FROM \""+mob.Name()+"\""),MUDCmdProcessor.METAFLAG_FORCED);
		}
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(!super.tick(ticking,tickID))
			return false;
		if(!(affected instanceof MOB))
			return true;
		tickTock++;
		if(tickTock < 2)
			return true;
		tickTock = 0;
		final MOB mob = (MOB)affected;
		if((mob.location() == null)
		||(!CMLib.flags().isAliveAwakeMobileUnbound(mob,true))
		||(mob.isInCombat()))
		{
			unInvoke();
			return false;
		}
		final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(mob);
		final CoffeeShop shop = (SK == null)?null:SK.getShop(mob);
		if(shop == null)
		{
			mob.tell(L("You have nothing to bark about.  Put something up for sale first."));
			unInvoke();
			return false;
		}
		final List<Item> waresV = new ArrayList<Item>();
		for(final Iterator<Environmental> i = shop.getStoreInventory(); i.hasNext();)
		{
			final Environmental E = i.next();
			if((E instanceof Item)
			&&(CMLib.flags().canBeSeenBy(E,mob)))
				waresV.add((Item)E);
		}
		if(waresV.size()==0)
			return true;
		final Item wareI = waresV.get(CMLib.dice().roll(1,waresV.size(),-1));
		if(wareI == null)
		{
			mob.tell(L("You have nothing for sale to bark about."));
			unInvoke();
			return false;
		}
		final Cost C = CMLib.coffeeShops().sellingPrice(mob,mob,wareI,SK,shop,true);
		final double price = (C == null)?0.0:C.priceD();
		final String wareName = CMLib.english().removeArticleLead(wareI.name());
		final String priceStr = CMLib.beanCounter().abbreviatedPrice(mob,price);
		CMLib.commands().postSay(mob,null,L(barkTemplates[CMLib.dice().roll(1,barkTemplates.length,-1)],wareName,priceStr,CMLib.english().makePlural(wareName),mob.location().getArea().Name()),false,false);
		enticeCustomers(mob,wareI,price);
		return true;
	}

	@Override
	public void unInvoke()
	{
		if(!(affected instanceof MOB))
			return;
		final MOB mob = (MOB)affected;
		super.unInvoke();
		if((canBeUninvoked())&&(mob.location() != null))
			mob.tell(L("You stop barking your wares."));
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final MOB target = mob;
		if(target.fetchEffect(ID()) != null)
		{
			failureTell(mob,target,auto,L("<S-NAME> <S-IS-ARE> already barking."),commands);
			return false;
		}
		if(CMLib.coffeeShops().getShopKeeper(mob) == null)
		{
			mob.tell(L("You have nothing to bark about.  Put something up for sale first."));
			return false;
		}
		if(!super.invoke(mob,commands,givenTarget,auto,asLevel))
			return false;

		final boolean success = proficiencyCheck(mob,(2*getXLEVELLevel(mob)),auto);

		final CMMsg msg = CMClass.getMsg(mob,target,this,auto?CMMsg.MASK_ALWAYS:CMMsg.MSG_DELICATE_SMALL_HANDS_ACT,CMMsg.MSG_DELICATE_SMALL_HANDS_ACT,CMMsg.MSG_DELICATE_SMALL_HANDS_ACT,auto?"":L("<S-NAME> start(s) barking <S-HIS-HER> wares."));
		if(success)
		{
			if(mob.location().okMessage(mob,msg))
			{
				mob.location().send(mob,msg);
				beneficialAffect(mob,target,asLevel,0);
			}
		}
		else
			return beneficialVisualFizzle(mob,target,auto?"":L("<S-NAME> can't seem to get a good bark going."));
		return success;
	}
}
