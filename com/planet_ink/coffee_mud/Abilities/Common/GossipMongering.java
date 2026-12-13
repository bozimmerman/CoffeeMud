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

/**
 * A shopkeeper who is writing down what was said on a public channel, and
 * then putting the resulting paper or magazine up for sale in their shop.
 * The recording itself takes time, so the rag only appears once the effect
 * upon the shopkeeper has ticked down to nothing.
 */
public class GossipMongering extends StdSkill
{
	@Override
	public String ID()
	{
		return "GossipMongering";
	}

	private final static String	localizedName	= CMLib.lang().L("Gossip Mongering");

	@Override
	public String name()
	{
		return localizedName;
	}

	private final static String	localizedStaticDisplay	= CMLib.lang().L("(Gossip Mongering)");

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
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_ECONOMIC;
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

	private static final String[]	triggerStrings	= I(new String[] { "GOSSIPMONGER", "GMONGER" });

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	protected List<String>	chanNamesV	= new Vector<String>();
	protected int			ticksLeft	= 0;

	@Override
	public boolean tick(final Tickable ticking, final int tickID)
	{
		if(!super.tick(ticking, tickID))
			return false;
		if((affected == null)||(!(affected instanceof MOB)))
			return true;
		final MOB mob = (MOB)affected;
		if((mob.location() == null)
		||(!CMLib.flags().isAliveAwakeMobileUnbound(mob, true)))
		{
			unInvoke();
			return true;
		}
		if(ticksLeft > 0)
		{
			ticksLeft--;
			return true;
		}
		final ShopKeeper SK = CMLib.coffeeShops().getShopKeeper(mob);
		final CoffeeShop shop = (SK == null)?null:SK.getShop(mob);
		if(shop == null)
		{
			mob.tell(L("You have no shop left to write your gossip down in."));
			unInvoke();
			return true;
		}
		final int num = adjustedLevel(mob, 0);
		final StringBuilder text = new StringBuilder("");
		for(final String chanName : chanNamesV)
		{
			final int chanIdx = CMLib.channels().getChannelIndex(chanName);
			if(chanIdx < 0)
				continue;
			final boolean areareq = CMLib.channels().getChannel(chanIdx).flags().contains(ChannelsLibrary.ChannelFlag.SAMEAREA);
			text.append(L("The @x1 channel, as it happened:\n\r", chanName));
			for(final ChannelsLibrary.ChannelMsg chanMsg : CMLib.channels().getChannelQue(chanIdx, 0, num, mob))
			{
				final CMMsg C = chanMsg.msg();
				if((C == null)||(C.source() == null))
					continue;
				if(!CMLib.channels().mayReadThisChannel(C.source(), areareq, mob, chanIdx, true))
					continue;
				String line = CMStrings.removeColors(C.othersMessage());
				if(line.startsWith("["))
				{
					final int x = line.indexOf("] ");
					if(x >= 0)
						line = line.substring(x + 2);
				}
				text.append(line).append("\n\r");
			}
			text.append("\n\r");
		}
		if(text.length() == 0)
		{
			mob.tell(L("There was no gossip worth writing down."));
			unInvoke();
			return true;
		}
		final String paperName = L("@x1's @x2 @x3", mob.Name(), CMParms.toListString(chanNamesV), (chanNamesV.size() > 1)?"Magazine":"Paper");
		final Item I = CMClass.getItem("GenReadable");
		if(I == null)
		{
			unInvoke();
			return true;
		}
		I.setName(paperName);
		I.setDisplayText(L("@x1 sits here for sale.", paperName));
		I.setDescription("");
		((com.planet_ink.coffee_mud.core.interfaces.Readable)I).setReadableText(text.toString());
		I.recoverPhyStats();
		final int copies = 5 + (mob.phyStats().level() / 5) + (2 * getXLEVELLevel(mob));
		shop.addStoreInventory(I, copies, 5);
		mob.tell(L("You put @x1 up for sale.", paperName));
		unInvoke();
		return true;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		final MOB target = mob;
		if(target.fetchEffect(ID()) != null)
		{
			failureTell(mob, target, auto, L("<S-NAME> <S-IS-ARE> already writing down the gossip."), commands);
			return false;
		}
		if(CMLib.coffeeShops().getShopKeeper(mob) == null)
		{
			mob.tell(L("You have no shop to write your gossip down in."));
			return false;
		}
		if(commands.size() == 0)
		{
			mob.tell(L("Write down the gossip from which channel?"));
			return false;
		}
		final List<String> chanNames = new Vector<String>();
		for(final String chanName : CMParms.parseCommas(CMParms.combine(commands, 0).toUpperCase(), true))
		{
			final int chanIdx = CMLib.channels().getChannelIndex(chanName);
			if((chanIdx < 0)||(!CMLib.channels().mayReadThisChannel(mob, chanIdx, true)))
			{
				mob.tell(L("You cannot write down the '@x1' channel.", chanName));
				return false;
			}
			chanNames.add(CMLib.channels().getChannel(chanIdx).name());
			if(chanNames.size() >= (1 + getX1Level(mob)))
				break;
		}

		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;

		final boolean success = proficiencyCheck(mob, 0, auto);

		final CMMsg msg = CMClass.getMsg(mob, target, this, auto?CMMsg.MASK_ALWAYS:CMMsg.MSG_DELICATE_HANDS_ACT, CMMsg.MSG_DELICATE_HANDS_ACT, CMMsg.MSG_DELICATE_HANDS_ACT, auto?"":L("<S-NAME> start(s) writing down the gossip."));
		if(success)
		{
			if(mob.location().okMessage(mob, msg))
			{
				mob.location().send(mob, msg);
				final Ability A = beneficialAffect(mob, target, asLevel, 0);
				if(A instanceof GossipMongering)
				{
					final GossipMongering G = (GossipMongering)A;
					G.chanNamesV = chanNames;
					G.ticksLeft = adjustedLevel(mob, 0) / (10 + (5 * getX1Level(mob)));
				}
			}
		}
		else
			return beneficialVisualFizzle(mob, target, auto?"":L("<S-NAME> can't seem to get the gossip down right."));
		return success;
	}
}
