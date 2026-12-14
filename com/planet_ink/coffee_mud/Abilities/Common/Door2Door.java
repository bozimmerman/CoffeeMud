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
public class Door2Door extends CommonSkill
{
	@Override
	public String ID()
	{
		return "Door2Door";
	}

	private final static String localizedName = CMLib.lang().L("Door to Door Sales");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String localizedStaticDisplay = CMLib.lang().L("(Door to Door Sales)");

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

	private static final String[] triggerStrings = I(new String[] { "DOORTODOOR", "DOOR2DOOR" });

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

	private final static String[] greetingTemplates = new String[]
	{
		CMLib.lang().L("Greetings @x1!  I'm @x2, and I have wares for sale."),
		CMLib.lang().L("Good day to you, @x1!  @x2 here, with fine goods to show you."),
		CMLib.lang().L("Hello there, @x1!  Name's @x2, and I'm glad I caught you."),
		CMLib.lang().L("Well met, @x1!  I'm @x2, and I've brought my cart right to your door."),
		CMLib.lang().L("@x1!  Just the customer I was hoping to find.  @x2's the name, selling's the game."),
		CMLib.lang().L("Pardon me, @x1!  I'm @x2, and I've got just the thing for you."),
		CMLib.lang().L("Ah, @x1!  Lucky day for us both.  I'm @x2, and I've wares worth a look."),
		CMLib.lang().L("Good morrow, @x1!  @x2 at your service, with goods of every kind."),
		CMLib.lang().L("@x1, a moment of your time!  I'm @x2, and I think you'll like what I have."),
		CMLib.lang().L("Hail, @x1!  @x2's the name, and fine wares are my trade.")
	};

	private final static String[] closerTemplates = new String[]
	{
		CMLib.lang().L("So, what would you like to buy today?"),
		CMLib.lang().L("Which one of these would you like to buy?"),
		CMLib.lang().L("Shall I wrap one of these up for you?"),
		CMLib.lang().L("What can I put you down for today?"),
		CMLib.lang().L("See anything you fancy?"),
		CMLib.lang().L("Just pick out your favorite, and it's yours."),
		CMLib.lang().L("Which of these shall I set aside for you?"),
		CMLib.lang().L("Any of these catch your eye?"),
		CMLib.lang().L("Care to take one of these home?"),
		CMLib.lang().L("Tell me which one you'd like, and I'll wrap it up.")
	};

	protected ExpireVector<MOB> pitched = null;
	protected MOB customerM = null;
	protected String[] pitchV = null;
	protected int lineI = 0;
	protected int tickTock = 0;
	protected String langID = null;
	protected Room lastRoom = null;

	protected boolean speaksLanguage(final MOB mob, final String languageID)
	{
		return (languageID == null) || (mob.fetchEffect(languageID) != null);
	}

	protected MOB pickCustomer(final MOB mob, final double cheapestPrice)
	{
		final List<MOB> choicesV = new ArrayList<MOB>();
		for(int i=0;i<mob.location().numInhabitants();i++)
		{
			final MOB M = mob.location().fetchInhabitant(i);
			if((M != null)
			&&(M != mob)
			&&(!pitched.contains(M))
			&&(!CMLib.flags().isAnimalIntelligence(M))
			&&(CMLib.flags().canBeSeenBy(mob,M))
			&&(CMLib.flags().canBeHeardSpeakingBy(mob,M))
			&&(CMLib.flags().isAliveAwakeMobileUnbound(M,true))
			&&(!M.isInCombat())
			&&(mob.mayIFight(M))
			&&(!mob.getGroupMembers(new HashSet<MOB>()).contains(M))
			&&(speaksLanguage(M,langID))
			&&(CMLib.beanCounter().getTotalAbsoluteNativeValue(M) >= cheapestPrice))
				choicesV.add(M);
		}
		if(choicesV.size() == 0)
			return null;
		return choicesV.get(CMLib.dice().roll(1,choicesV.size(),-1));
	}

	protected void startPitch(final MOB mob, final MOB M, final ShopKeeper SK, final CoffeeShop shop, final List<Item> waresV)
	{
		final Language spokenL = CMLib.utensils().getLanguageSpoken(mob);
		langID = (spokenL == null) ? null : spokenL.ID();
		Collections.sort(waresV, new Comparator<Item>()
		{
			@Override
			public int compare(final Item I1, final Item I2)
			{
				return Double.compare(I2.value(), I1.value());
			}
		});
		final List<String> linesV = new ArrayList<String>(5);
		linesV.add(L(greetingTemplates[CMLib.dice().roll(1,greetingTemplates.length,-1)],CMLib.english().removeArticleLead(M.name()),mob.Name()));
		for(int i=0;(i<waresV.size())&&(i<3);i++)
		{
			final Item wareI = waresV.get(i);
			final Cost C = CMLib.coffeeShops().sellingPrice(mob,mob,wareI,SK,shop,true);
			final double price = (C == null) ? 0.0 : C.priceD();
			linesV.add(L("@x1, just @x2!",CMLib.english().removeArticleLead(wareI.name()),CMLib.beanCounter().abbreviatedPrice(mob,price)));
		}
		linesV.add(L(closerTemplates[CMLib.dice().roll(1,closerTemplates.length,-1)]));
		pitchV = linesV.toArray(new String[0]);
		lineI = 0;
		customerM = M;
	}

	protected void finishPitch(final MOB mob)
	{
		final MOB M = customerM;
		final String startLangID = langID;
		customerM = null;
		pitchV = null;
		lineI = 0;
		if((M == null) || (M.location() != mob.location()))
			return;
		pitched.add(M);
		final Language spokenL = CMLib.utensils().getLanguageSpoken(mob);
		final String nowLangID = (spokenL == null) ? null : spokenL.ID();
		if((!speaksLanguage(M,nowLangID))
		||((!((startLangID == null) ? (nowLangID == null) : startLangID.equals(nowLangID)))
			&&(!speaksLanguage(M,startLangID))))
		{
			mob.tell(L("@x1 looks bewildered at your change of tongue, and loses interest.",M.name()));
			return;
		}
		final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(mob);
		final CoffeeShop shop = (SK == null) ? null : SK.getShop(mob);
		if(shop == null)
			return;
		Item bestI = null;
		double bestPrice = -1.0;
		for(final Iterator<Environmental> i = shop.getStoreInventory(); i.hasNext();)
		{
			final Environmental E = i.next();
			if(!(E instanceof Item))
				continue;
			final Cost C = CMLib.coffeeShops().sellingPrice(mob,mob,(Item)E,SK,shop,true);
			final double price = (C == null) ? 0.0 : C.priceD();
			if((price > bestPrice)
			&&(CMLib.beanCounter().getTotalAbsoluteNativeValue(M) >= price))
			{
				bestPrice = price;
				bestI = (Item)E;
			}
		}
		if(bestI == null)
		{
			mob.tell(L("@x1 doesn't have the coin for anything you are selling.",M.name()));
			return;
		}
		int save = M.charStats().getSave(CharStats.STAT_SAVE_JUSTICE);
		if(SK instanceof Merchant)
			save -= ((Merchant)SK).getMonthsActive(mob);
		if((CMLib.dice().rollPercentage() + getXLEVELLevel(mob) <= save)
		||(!proficiencyCheck(mob,0,false)))
		{
			mob.tell(L("@x1 isn't buying what you are selling today.",M.name()));
			return;
		}
		M.doCommand(CMParms.parse("BUY \""+bestI.name()+"\" FROM \""+mob.Name()+"\""),MUDCmdProcessor.METAFLAG_FORCED);
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(super.amDestroyed||super.unInvoked)
			return false;
		if(!(affected instanceof MOB))
			return true;
		final MOB mob = (MOB)affected;
		if((mob.location() == null)
		||(!CMLib.flags().isAliveAwakeMobileUnbound(mob,true))
		||(mob.isInCombat()))
		{
			unInvoke();
			return false;
		}
		if(pitched == null)
			pitched = new ExpireVector<MOB>(CMProps.getMillisPerMudHour());
		if(mob.location() != lastRoom)
		{
			lastRoom = mob.location();
			customerM = null;
			pitchV = null;
		}
		if((customerM != null)
		&&((customerM.location() != mob.location())
			||(!CMLib.flags().isAliveAwakeMobileUnbound(customerM,true))
			||(customerM.isInCombat())
			||(!CMLib.flags().canBeSeenBy(mob,customerM))
			||(!CMLib.flags().canBeHeardSpeakingBy(mob,customerM))))
		{
			customerM = null;
			pitchV = null;
		}
		tickTock++;
		if(tickTock < 2)
			return true;
		tickTock = 0;
		if(pitchV == null)
		{
			final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(mob);
			final CoffeeShop shop = (SK == null) ? null : SK.getShop(mob);
			if(shop == null)
			{
				mob.tell(L("You have nothing to pitch to anyone.  Put something up for sale first."));
				unInvoke();
				return false;
			}
			final List<Item> waresV = new ArrayList<Item>();
			double cheapestPrice = -1.0;
			for(final Iterator<Environmental> i = shop.getStoreInventory(); i.hasNext();)
			{
				final Environmental E = i.next();
				if((E instanceof Item)
				&&(CMLib.flags().canBeSeenBy(E,mob)))
				{
					final Cost C = CMLib.coffeeShops().sellingPrice(mob,mob,(Item)E,SK,shop,true);
					final double price = (C == null) ? 0.0 : C.priceD();
					if((cheapestPrice < 0.0) || (price < cheapestPrice))
						cheapestPrice = price;
					waresV.add((Item)E);
				}
			}
			if(waresV.size() == 0)
				return true;
			final MOB M = pickCustomer(mob,cheapestPrice);
			if(M != null)
				startPitch(mob,M,SK,shop,waresV);
		}
		if(pitchV == null)
			return true;
		if(lineI < pitchV.length)
		{
			CMLib.commands().postSay(mob,customerM,pitchV[lineI],false,false);
			lineI++;
			return true;
		}
		finishPitch(mob);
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
			mob.tell(L("You stop your door to door sales pitch."));
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		if(mob.fetchEffect(ID()) != null)
		{
			failureTell(mob,mob,auto,L("<S-NAME> <S-IS-ARE> already going door to door."),commands);
			return false;
		}
		if(CMLib.coffeeShops().getShopKeeper(mob) == null)
		{
			mob.tell(L("You have nothing to pitch to anyone.  Put something up for sale first."));
			return false;
		}
		if(!super.invoke(mob,commands,givenTarget,auto,asLevel))
			return false;

		final boolean success = proficiencyCheck(mob,0,auto);

		final CMMsg msg = CMClass.getMsg(mob,mob,this,auto?CMMsg.MASK_ALWAYS:CMMsg.MSG_SPEAK,CMMsg.MSG_SPEAK,CMMsg.MSG_SPEAK,auto?"":L("<S-NAME> start(s) pitching <S-HIS-HER> wares door to door."));
		if(success)
		{
			if(mob.location().okMessage(mob,msg))
			{
				mob.location().send(mob,msg);
				beneficialAffect(mob,mob,asLevel,0);
			}
		}
		else
			return beneficialVisualFizzle(mob,mob,auto?"":L("<S-NAME> can't get a sales pitch together."));
		return success;
	}
}
