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
public class InsiderTrading extends CommonSkill
{
	@Override
	public String ID()
	{
		return "InsiderTrading";
	}

	@Override
	public String name()
	{
		return localizedName;
	}

	@Override
	public String displayText()
	{
		return "";
	}

	@Override
	public String[] triggerStrings()
	{
		return triggerStrings;
	}

	private final static String localizedName = CMLib.lang().L("Insider Trading");
	private static final String[] triggerStrings = I(new String[] { "INSIDETRADE" });

	@Override
	public int classificationCode()
	{
		return Ability.ACODE_COMMON_SKILL | Ability.DOMAIN_CRIMINAL;
	}

	@Override
	public int abstractQuality()
	{
		return Ability.QUALITY_INDIFFERENT;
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
	public int usageType()
	{
		return USAGE_MANA;
	}

	@Override
	protected int overrideMana()
	{
		return Ability.COST_ALL;
	}

	protected Behavior findStockMarket(final MOB mob)
	{
		final Room R = mob.location();
		if(R == null)
			return null;
		final Area A = R.getArea();
		if(A == null)
			return null;
		Behavior B = A.fetchBehavior("StockMarket");
		if(B != null)
			return B;
		final List<Area> parents = A.getParentsRecurse();
		if(parents != null)
		{
			for(final Area P : parents)
			{
				B = P.fetchBehavior("StockMarket");
				if(B != null)
					return B;
			}
		}
		return null;
	}

	@Override
	public boolean invoke(final MOB mob, final List<String> commands, final Physical givenTarget, final boolean auto, final int asLevel)
	{
		if(commands.size() < 2)
		{
			mob.tell(L("Usage: INSIDETRADE [STOCK] [UP/DOWN]"));
			return false;
		}
		final String dirStr = commands.get(commands.size()-1).trim().toUpperCase();
		final boolean up;
		if(dirStr.equals("UP"))
			up = true;
		else
		if(dirStr.equals("DOWN"))
			up = false;
		else
		{
			mob.tell(L("Usage: INSIDETRADE [STOCK] [UP/DOWN]"));
			return false;
		}
		final String stockQuery = CMParms.combine(commands, 0, commands.size()-1).trim();
		if(stockQuery.length() == 0)
		{
			mob.tell(L("Usage: INSIDETRADE [STOCK] [UP/DOWN]"));
			return false;
		}
		final Room R = mob.location();
		if(R == null)
			return false;
		final Area A = R.getArea();
		if(A == null)
		{
			mob.tell(L("You can't do that here."));
			return false;
		}
		final String areaName = A.Name();
		final Behavior marketB = findStockMarket(mob);
		if(marketB == null)
		{
			mob.tell(L("There is no stock market here."));
			return false;
		}
		if(!CMath.s_bool(marketB.getStat("PLAYINFLU " + areaName)))
		{
			mob.tell(L("The stock market here does not allow player influence."));
			return false;
		}
		final String stocksStr = marketB.getStat("STOCKS " + areaName);
		if(stocksStr.length() == 0)
		{
			mob.tell(L("There are no stocks available to influence here."));
			return false;
		}
		String chosenKey = null;
		String chosenName = null;
		final List<String> matchKeys = new Vector<String>();
		final List<String> matchNames = new Vector<String>();
		final List<String> areaKeys = new Vector<String>();
		final List<String> areaNames = new Vector<String>();
		final String qLower = stockQuery.toLowerCase();
		for(final String line : stocksStr.split("\n"))
		{
			final List<String> fields = CMParms.parseTabs(line, false);
			if(fields.size() < 3)
				continue;
			final String key = fields.get(0);
			final String stockName = fields.get(1);
			final String stockArea = fields.get(2);
			if(stockName.equalsIgnoreCase(stockQuery))
			{
				chosenKey = key;
				chosenName = stockName;
				break;
			}
			if(stockName.toLowerCase().indexOf(qLower) >= 0)
			{
				if(!matchKeys.contains(key))
				{
					matchKeys.add(key);
					matchNames.add(stockName);
				}
			}
			else
			if(stockArea.toLowerCase().indexOf(qLower) >= 0)
			{
				if(!areaKeys.contains(key))
				{
					areaKeys.add(key);
					areaNames.add(stockName);
				}
			}
		}
		if(chosenKey == null)
		{
			if(matchKeys.size() == 1)
			{
				chosenKey = matchKeys.get(0);
				chosenName = matchNames.get(0);
			}
			else
			if(matchKeys.size() > 1)
			{
				mob.tell(L("'@x1' matches more than one stock: @x2.  Please be more specific.", stockQuery, CMParms.toListString(matchNames)));
				return false;
			}
			else
			if(areaKeys.size() == 1)
			{
				chosenKey = areaKeys.get(0);
				chosenName = areaNames.get(0);
			}
			else
			if(areaKeys.size() > 1)
			{
				mob.tell(L("'@x1' matches more than one stock: @x2.  Please be more specific.", stockQuery, CMParms.toListString(areaNames)));
				return false;
			}
			else
			{
				mob.tell(L("No stock here matches '@x1'.", stockQuery));
				return false;
			}
		}
		if(!super.invoke(mob, commands, givenTarget, auto, asLevel))
			return false;

		final boolean success=proficiencyCheck(mob,0,auto);

		final CMMsg msg=CMClass.getMsg(mob,null,this,CMMsg.MSG_OK_VISUAL,L("<S-NAME> use(s) insider knowledge to influence @x1.",chosenName));
		if(success)
		{
			if(R.okMessage(mob,msg))
			{
				R.send(mob,msg);
				final int amount=Math.max(1,adjustedLevel(mob,asLevel)/10);
				final int roll=CMLib.dice().rollPercentage();
				final String influenceDir;
				if(roll<=75)
					influenceDir=up?"POSITIVE":"NEGATIVE";
				else
				if(roll<=95)
					influenceDir="VARIABLE";
				else
					influenceDir=up?"NEGATIVE":"POSITIVE";
				marketB.setStat("INFLUENCE",areaName+"\t"+chosenKey+"\t"+influenceDir+"\t"+amount);
			}
		}
		else
			return beneficialVisualFizzle(mob,null,auto?"":L("<S-NAME> attempt(s) to use insider knowledge, but fails."));
		return success;
	}
}
