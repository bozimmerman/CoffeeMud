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
/**
 * A running advertising campaign, bought when the shopkeeper advertises and
 * lasting until its messages run out, or until another campaign is bought.
 * Each message goes out on the next channel of the campaign, and every mob in
 * the area who fails to shrug it off walks to the shop and spends the
 * allowance the advertisement provided.
 */
public class Advertising extends CommonSkill
{

	@Override
	public String ID()
	{
		return "Advertising";
	}

	private final static String	localizedName	= CMLib.lang().L("Advertising");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String	localizedStaticDisplay	= CMLib.lang().L("(Advertising)");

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

	protected static final String[]	triggerStrings	= I(new String[] { "ADVERTISE", "ADVERTISING" });
	protected static final String[]	FREQ_CODES		= { "HOURLY", "DAILY", "WEEKLY", "MONTHLY", "YEARLY" };
	protected static final int[]	FREQ_SAVE_ADJ	= { 50, 10, 0, -10, -25 };

	protected List<String>			channelNames	= new Vector<String>();
	protected String				adMsg			= "";
	protected int					freqCode		= 0;
	protected long					freqTicks		= 0;
	protected long					tickCounter		= 0;
	protected int					messagesLeft	= 0;
	protected int					messagesSent	= 0;
	protected double				allowance		= 0.0;
	protected final List<MOB>		shoppers		= new Vector<MOB>();

	@Override
	public void initializeClass()
	{
		if(!uninvokeEmptiesV.contains(ID()))
			uninvokeEmptiesV.add(ID());
	}
	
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
	protected int overrideMana()
	{
		return Ability.COST_ALL;
	}

	protected void attract(final MOB mob, final int channelIdx)
	{
		super.initializeClass();
		final Area A = mob.location().getArea();
		final int level = adjustedLevel(mob,0);
		final int maxMobs = 5 + (level / 5);
		final ChannelsLibrary.CMChannel chan = CMLib.channels().getChannel(channelIdx);
		int affected = shoppers.size();
		for(final Enumeration<Room> e = A.getMetroMap(); (e.hasMoreElements())&&(affected < maxMobs); )
		{
			final Room R = e.nextElement();
			for(final Enumeration<MOB> m = R.inhabitants(); (m.hasMoreElements())&&(affected < maxMobs); )
			{
				final MOB M = m.nextElement();
				if(M != mob)
				if((M != mob)
				&&(!shoppers.contains(M))
				&&(!CMLib.flags().isAnimalIntelligence(M))
				&&(CMLib.flags().canBeSeenBy(M,mob))
				&&(CMLib.flags().isAliveAwakeMobileUnbound(M,true))
				&&(!M.isInCombat())
				&&(mob.mayIFight(M))
				&&(CMLib.masking().maskCheck(chan.mask(),M,true))
				&&((!M.isPlayer())||(CMLib.channels().mayReadThisChannel(M,channelIdx,true)))
				&&(CMLib.dice().roll(1,100,0) > (M.charStats().getSave(CharStats.STAT_SAVE_JUSTICE)+FREQ_SAVE_ADJ[freqCode]+((M.phyStats().level()-level)*5))))
				{
					shoppers.add(M);
					affected++;
				}
			}
		}
	}

	protected void moveShoppers(final MOB mob)
	{
		final Room shopR = mob.location();
		for(int s = shoppers.size()-1; s >= 0; s--)
		{
			final MOB M = shoppers.get(s);
			if((M.location() == null)
			||(!CMLib.flags().isAliveAwakeMobileUnbound(M,true))
			||(shopR == null))
			{
				CMLib.tracking().stopTracking(M);
				shoppers.remove(s);
				continue;
			}
			if(M.location() != shopR)
			{
				CMLib.tracking().autoTrack(M,shopR);
				continue;
			}
			shoppers.remove(s);
			final double originalD = CMLib.beanCounter().getTotalAbsoluteNativeValue(M);
			CMLib.beanCounter().addMoney(M,allowance);
			final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(mob);
			final CoffeeShop shop = (SK == null) ? null : SK.getShop(mob);
			if(shop != null)
			{
				final List<Item> waresV = new Vector<Item>();
				for(final Iterator<Environmental> i = shop.getStoreInventory(); i.hasNext(); )
				{
					final Environmental E = i.next();
					if((E instanceof Item)&&(CMLib.flags().canBeSeenBy(E,M)))
						waresV.add((Item)E);
				}
				if(waresV.size() > 0)
				{
					final Item wareI = waresV.get(CMLib.dice().roll(1,waresV.size(),-1));
					M.doCommand(CMParms.parse("BUY \""+wareI.name()+"\" FROM \""+mob.Name()+"\""),MUDCmdProcessor.METAFLAG_FORCED);
				}
			}
			final double afterD = CMLib.beanCounter().getTotalAbsoluteNativeValue(M);
			if(afterD > originalD)
				CMLib.beanCounter().subtractMoney(M,afterD-originalD);
			CMLib.tracking().stopTracking(M);
			CMLib.tracking().markToWanderHomeLater(M,0);
		}
	}

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(!super.tick(ticking,tickID))
			return false;
		if(!(affected instanceof MOB))
			return true;
		final MOB mob = (MOB)affected;
		if((mob.location() == null)
		||(!CMLib.flags().isAliveAwakeMobileUnbound(mob,true))
		||(mob.isInCombat())
		||(mob.fetchEffect("Merchant") == null))
		{
			unInvoke();
			return false;
		}
		if((messagesLeft > 0)&&(++tickCounter >= freqTicks))
		{
			tickCounter = 0;
			final String channelName = channelNames.get(messagesSent % channelNames.size());
			final int channelIdx = CMLib.channels().getChannelIndex(channelName);
			mob.doCommand(CMParms.parse(channelName+" "+adMsg),MUDCmdProcessor.METAFLAG_FORCED);
			messagesSent++;
			messagesLeft--;
			attract(mob,channelIdx);
		}
		moveShoppers(mob);
		if((messagesLeft <= 0)&&(shoppers.isEmpty()))
			unInvoke();
		return true;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final MOB target = mob;
		if((commands.size() < 3)
		||(mob.location() == null))
		{
			mob.tell(L("Advertise on which channel(s), how often, and with what message?  Try: ADVERTISE LOCAL DAILY Best weapons in town!"));
			return false;
		}
		final Pair<String,Integer> artsyP = mob.fetchExpertise("TUNING");
		final int artsyRanks = (artsyP == null) ? 0 : artsyP.second.intValue();
		final List<String> channelNamesV = new Vector<String>();
		for(final String channelName : CMParms.parseAny(commands.get(0),'/',false,false))
		{
			final int channelIdx = CMLib.channels().getChannelIndex(channelName.trim());
			if((channelName.trim().length() == 0)
			||(channelIdx < 0))
			{
				mob.tell(L("There is no @x1 channel to advertise on.",channelName));
				return false;
			}
			final ChannelsLibrary.CMChannel chan = CMLib.channels().getChannel(channelIdx);
			if((chan == null)||(!CMLib.masking().maskCheck(chan.mask(),mob,true)))
			{
				mob.tell(L("You are not allowed to advertise on @x1.",channelName.trim().toUpperCase()));
				return false;
			}
			channelNamesV.add(channelName.trim().toUpperCase());
		}
		if(channelNamesV.size() == 0)
		{
			mob.tell(L("Advertise on which channel?"));
			return false;
		}
		if(channelNamesV.size() > (1 + artsyRanks))
		{
			mob.tell(L("You may only advertise on @x1 channel(s).",""+(1+artsyRanks)));
			return false;
		}
		int freqCode = -1;
		for(int f = 0; f < FREQ_CODES.length; f++)
		{
			if(FREQ_CODES[f].startsWith(commands.get(1).toUpperCase().trim()))
			{
				freqCode = f;
				break;
			}
		}
		if(freqCode < 0)
		{
			mob.tell(L("'@x1' is not a valid advertising frequency.  Try hourly, daily, weekly, monthly, or yearly.",commands.get(1)));
			return false;
		}
		final String adMsg = CMParms.combine(commands,2);
		if(adMsg.trim().length() == 0)
		{
			mob.tell(L("Advertise with what message?"));
			return false;
		}
		if(mob.fetchEffect("Merchant") == null)
		{
			mob.tell(L("You must be marketeering before you can advertise."));
			return false;
		}
		final int level = adjustedLevel(mob,asLevel);
		final double costD = 10.0 * level;
		if(CMLib.beanCounter().getTotalAbsoluteNativeValue(mob) < costD)
		{
			mob.tell(L("You need @x1 to advertise.",CMLib.beanCounter().nameCurrencyLong(mob,costD)));
			return false;
		}
		final TimeClock clock = CMLib.time().globalClock();
		final long hourTicks = CMProps.getTicksPerMudHour();
		final long dayTicks = hourTicks * clock.getHoursInDay();
		final long monthTicks = dayTicks * clock.getDaysInMonth();
		long freqTicks = hourTicks;
		if(freqCode == 1)
			freqTicks = dayTicks;
		else
		if(freqCode == 2)
			freqTicks = dayTicks * 7;
		else
		if(freqCode == 3)
			freqTicks = monthTicks;
		else
		if(freqCode == 4)
			freqTicks = monthTicks * clock.getMonthsInYear();

		if(!super.invoke(mob,commands,givenTarget,auto,asLevel))
			return false;

		final boolean success = proficiencyCheck(mob,(2*getXLEVELLevel(mob)),auto);

		final CMMsg msg = CMClass.getMsg(mob,target,this,CMMsg.MSG_DELICATE_HANDS_ACT,auto?"":L("<S-NAME> start(s) advertising <S-HIS-HER> wares."),auto?"":L("You start advertising your wares."),auto?"":L("<S-NAME> start(s) advertising <S-HIS-HER> wares."));
		if(success)
		{
			if(mob.location().okMessage(mob,msg))
			{
				mob.location().send(mob,msg);
				final Ability oldA = mob.fetchEffect(ID());
				if(oldA != null)
					oldA.unInvoke();
				beneficialAffect(mob,target,asLevel,0);
				final Ability newA = mob.fetchEffect(ID());
				if(newA instanceof Advertising)
				{
					final Advertising A = (Advertising)newA;
					A.channelNames = channelNamesV;
					A.adMsg = adMsg;
					A.freqCode = freqCode;
					A.freqTicks = freqTicks;
					A.messagesLeft = 4 + (level / 10);
					A.messagesSent = 0;
					A.tickCounter = 0;
					A.allowance = 100.0 * level;
					CMLib.beanCounter().subtractMoney(mob,costD);
				}
			}
		}
		else
			return beneficialVisualFizzle(mob,null,auto?"":L("<S-NAME> can't get anyone to listen to <S-HIS-HER> advertising."));
		return success;
	}

	@Override
	public void unInvoke()
	{
		final MOB mob = (affected instanceof MOB) ? (MOB)affected : null;
		for(final MOB M : shoppers)
			CMLib.tracking().stopTracking(M);
		shoppers.clear();
		super.unInvoke();
		if((mob != null)&&(canBeUninvoked()))
			mob.tell(L("Your advertising campaign is over."));
	}

}
